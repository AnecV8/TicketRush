package fr.esgi.ticketrush.reservation.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;

/**
 * Port du stock de places (ADR 0013). Chaque méthode est une seule requête SQL conditionnelle : c'est la base qui
 * arbitre entre deux acheteurs, jamais un « lire puis écrire » dans le code Java.
 */
public interface Stock {

    /** Crée la vente et ses places. Idempotent : sans effet si la vente existe déjà (événement reçu deux fois). */
    boolean ouvrirVente(UUID spectacleId, String devise, List<PlaceReservee> places);

    Optional<String> devise(UUID spectacleId);

    /**
     * Bloque, pour cette réservation, celles des places demandées qui sont encore libres, et les renvoie.
     * Si la liste renvoyée est plus courte que la demande, l'appelant doit annuler sa transaction.
     */
    List<PlaceReservee> bloquer(UUID spectacleId, List<UUID> placeIds, UUID reservationId);

    /** Remet en vente les places bloquées par cette réservation (expiration ou paiement refusé). */
    void liberer(UUID reservationId);

    /** Passe les places bloquées par cette réservation en vendues et émet un billet par place ; renvoie le nombre vendu. */
    int vendre(UUID reservationId, String compte, Instant maintenant);

    /** Marque la vente épuisée si toutes ses places sont vendues ; renvoie true une seule fois par vente. */
    boolean marquerEpuiseeSiToutEstVendu(UUID spectacleId, Instant maintenant);

    long placesVendues(UUID spectacleId);

    /** Plan de salle : toutes les places de la vente, libres ou non. */
    List<EtatPlace> etatDesPlaces(UUID spectacleId);
}
