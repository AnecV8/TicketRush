package fr.esgi.ticketrush.reservation.application;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;
import fr.esgi.ticketrush.reservation.domaine.PlacesIndisponibles;
import fr.esgi.ticketrush.reservation.domaine.Reservation;

/**
 * Cas d'utilisation de l'acheteur admis : bloquer des places (Q1, Q2).
 * Tout se passe dans une seule transaction : si une seule place manque, rien n'est bloqué.
 */
@Service
public class ReserverPlaces {

    private final Stock stock;
    private final Reservations reservations;
    private final Clock horloge;
    private final Duration dureeBlocage;

    public ReserverPlaces(Stock stock, Reservations reservations, Clock horloge,
                          @Value("${ticketrush.reservation.duree-blocage}") Duration dureeBlocage) {
        this.stock = stock;
        this.reservations = reservations;
        this.horloge = horloge;
        this.dureeBlocage = dureeBlocage;
    }

    @Transactional
    public Reservation executer(Demande demande) {
        // Requête rejouée (même clé d'idempotence) : on renvoie la réservation déjà faite, sans rien bloquer de plus.
        if (demande.cleIdempotence() != null) {
            Optional<Reservation> deja = reservations.trouverParCle(demande.compte(), demande.cleIdempotence());
            if (deja.isPresent()) {
                return deja.get();
            }
        }
        // Défense en profondeur (ADR 0006, §3) : le jeton d'admission doit avoir été émis pour cette vente.
        if (!demande.spectacleId().equals(demande.venteAdmise())) {
            throw new AdmissionRefusee("admission_autre_vente", "Le jeton d'admission a été émis pour une autre vente");
        }
        Reservation.verifierDemande(demande.placeIds());
        String devise = stock.devise(demande.spectacleId())
                .orElseThrow(() -> new Introuvable("Vente inconnue : " + demande.spectacleId()));

        UUID id = UUID.randomUUID();
        // Le cœur du zéro survente (ADR 0013) : une seule requête SQL qui ne prend que les places encore libres.
        List<PlaceReservee> obtenues = stock.bloquer(demande.spectacleId(), demande.placeIds(), id);
        if (obtenues.size() != demande.placeIds().size()) {
            // L'exception annule la transaction : les places obtenues sont relâchées aussitôt.
            throw new PlacesIndisponibles(demande.placeIds().size(), obtenues.size());
        }
        Reservation reservation = Reservation.bloquer(id, demande.compte(), demande.spectacleId(), obtenues, devise,
                demande.cleIdempotence(), horloge.instant(), dureeBlocage);
        reservations.ajouter(reservation);
        return reservation;
    }

    /**
     * @param compte         sujet du jeton d'accès (Keycloak)
     * @param venteAdmise    vente inscrite dans le jeton d'admission (claim « vente »)
     * @param cleIdempotence en-tête Idempotency-Key, facultatif
     */
    public record Demande(String compte, UUID venteAdmise, UUID spectacleId, List<UUID> placeIds, String cleIdempotence) {
    }
}
