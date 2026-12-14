package fr.esgi.ticketrush.reservation.application;

/** Vente ou réservation inconnue, ou réservation d'un autre compte (on ne dit pas laquelle : 404 dans les deux cas). */
public class Introuvable extends RuntimeException {

    public Introuvable(String message) {
        super(message);
    }
}
