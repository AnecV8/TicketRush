package fr.esgi.ticketrush.reservation.domaine;

/** Une demande contredit une règle de la réservation : elle est refusée sans rien modifier. */
public class RegleMetierNonRespectee extends RuntimeException {

    public RegleMetierNonRespectee(String message) {
        super(message);
    }
}
