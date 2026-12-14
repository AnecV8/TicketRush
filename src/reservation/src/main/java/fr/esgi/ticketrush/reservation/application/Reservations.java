package fr.esgi.ticketrush.reservation.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import fr.esgi.ticketrush.reservation.domaine.Reservation;

/** Port des réservations enregistrées. */
public interface Reservations {

    void ajouter(Reservation reservation);

    Optional<Reservation> trouver(UUID id);

    Optional<Reservation> trouverParCle(String compte, String cleIdempotence);

    /**
     * Enregistre le nouveau statut, avec un verrou optimiste : si quelqu'un a modifié la réservation depuis sa lecture,
     * lève ModificationConcurrente et n'écrit rien.
     */
    void enregistrer(Reservation reservation);

    /** Réservations non terminées dont l'expiration est passée, les plus anciennes d'abord. */
    List<UUID> aExaminer(Instant maintenant, int limite);
}
