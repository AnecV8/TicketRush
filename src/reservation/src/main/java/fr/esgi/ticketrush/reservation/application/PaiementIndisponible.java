package fr.esgi.ticketrush.reservation.application;

/** Le prestataire n'a pas répondu : les places restent bloquées, l'acheteur peut réessayer avant l'expiration (Q3). */
public class PaiementIndisponible extends RuntimeException {

    public PaiementIndisponible(String motif) {
        super("Paiement momentanément indisponible (" + motif + "), réessayez avant l'expiration de la réservation");
    }
}
