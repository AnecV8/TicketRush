package fr.esgi.ticketrush.reservation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import fr.esgi.ticketrush.reservation.domaine.Reservation;
import fr.esgi.ticketrush.reservation.domaine.ResultatPaiement;
import fr.esgi.ticketrush.reservation.domaine.StatutReservation;
import fr.esgi.ticketrush.reservation.domaine.StockEpuise;
import fr.esgi.ticketrush.reservation.domaine.VenteConfirmee;

/**
 * Orchestrateur de la saga de paiement (ADR 0014). Trois étapes, jamais d'appel réseau dans une transaction :
 * <ol>
 *   <li>transaction 1 : la réservation passe en PAIEMENT_EN_COURS ;</li>
 *   <li>appel au prestataire, hors transaction (il peut être lent ou en panne, Q3) ;</li>
 *   <li>transaction 2 : selon la réponse, confirmer (places vendues, billets, VenteConfirmee dans l'outbox),
 *       compenser (paiement refusé : places libérées) ou revenir en attente (prestataire indisponible).</li>
 * </ol>
 */
@Service
public class PayerReservation {

    private final Reservations reservations;
    private final Stock stock;
    private final BoiteEnvoi boiteEnvoi;
    private final PrestatairePaiement prestataire;
    private final TransactionTemplate transaction;
    private final Clock horloge;

    public PayerReservation(Reservations reservations, Stock stock, BoiteEnvoi boiteEnvoi, PrestatairePaiement prestataire,
                            TransactionTemplate transaction, Clock horloge) {
        this.reservations = reservations;
        this.stock = stock;
        this.boiteEnvoi = boiteEnvoi;
        this.prestataire = prestataire;
        this.transaction = transaction;
        this.horloge = horloge;
    }

    public Reservation executer(UUID reservationId, String compte) {
        // Étape 1. Déjà confirmée (requête de paiement rejouée) : on renvoie le résultat, sans débiter une 2e fois.
        Reservation enCours = transaction.execute(statut -> {
            Reservation reservation = charger(reservationId, compte);
            if (reservation.statut() == StatutReservation.CONFIRMEE) {
                return reservation;
            }
            reservation.commencerPaiement(horloge.instant());
            reservations.enregistrer(reservation);
            return reservation;
        });
        if (enCours.statut() == StatutReservation.CONFIRMEE) {
            return enCours;
        }

        // Étape 2. Hors transaction : aucune connexion à la base n'est tenue pendant l'attente du prestataire.
        ResultatPaiement resultat = prestataire.debiter(reservationId, enCours.montantTotalCentimes(), enCours.devise());

        // Étape 3.
        Reservation finale = transaction.execute(statut -> {
            Reservation reservation = charger(reservationId, compte);
            Instant maintenant = horloge.instant();
            switch (resultat) {
                case ResultatPaiement.Accepte accepte -> confirmer(reservation, maintenant);
                case ResultatPaiement.Refuse refuse -> {
                    reservation.annuler();
                    stock.liberer(reservationId); // compensation
                }
                case ResultatPaiement.Indisponible indisponible -> reservation.remettreEnAttente();
            }
            reservations.enregistrer(reservation);
            return reservation;
        });
        if (resultat instanceof ResultatPaiement.Indisponible indisponible) {
            throw new PaiementIndisponible(indisponible.motif());
        }
        return finale;
    }

    private void confirmer(Reservation reservation, Instant maintenant) {
        VenteConfirmee vente = reservation.confirmer(maintenant);
        int vendues = stock.vendre(reservation.id(), reservation.compte(), maintenant);
        if (vendues != reservation.places().size()) {
            // Ne doit jamais arriver : une place bloquée n'est libérée que par cette réservation. Si c'est le cas,
            // on annule toute la transaction plutôt que de confirmer une vente incomplète.
            throw new IllegalStateException("Places bloquées introuvables pour la réservation " + reservation.id());
        }
        boiteEnvoi.deposer(vente);
        if (stock.marquerEpuiseeSiToutEstVendu(reservation.spectacleId(), maintenant)) {
            boiteEnvoi.deposer(new StockEpuise(reservation.spectacleId(), stock.placesVendues(reservation.spectacleId()), maintenant));
        }
    }

    private Reservation charger(UUID reservationId, String compte) {
        return reservations.trouver(reservationId)
                .filter(reservation -> reservation.appartientA(compte))
                .orElseThrow(() -> new Introuvable("Réservation inconnue : " + reservationId));
    }
}
