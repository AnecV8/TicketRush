package fr.esgi.ticketrush.reservation.application;

/** Le jeton d'admission est invalide, ou a été émis pour un autre compte ou une autre vente (ADR 0006, Q12, Q13). */
public class AdmissionRefusee extends RuntimeException {

    private final String motif;

    public AdmissionRefusee(String motif, String message) {
        super(message);
        this.motif = motif;
    }

    public String motif() {
        return motif;
    }
}
