package fr.esgi.ticketrush.reservation.application;

import java.util.UUID;

/** La réservation a changé depuis sa lecture (par exemple : expirée pendant qu'on la payait). Rien n'a été écrit. */
public class ModificationConcurrente extends RuntimeException {

    public ModificationConcurrente(UUID reservationId) {
        super("La réservation " + reservationId + " a été modifiée en même temps");
    }
}
