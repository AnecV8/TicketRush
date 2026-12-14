package fr.esgi.ticketrush.reservation.domaine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Fait publié quand un paiement est accepté (contrat contrats/reservation/VenteConfirmee.v1). */
public record VenteConfirmee(UUID reservationId, UUID spectacleId, List<PlaceReservee> places,
                             long montantTotalCentimes, String devise, Instant confirmeeLe) {
}
