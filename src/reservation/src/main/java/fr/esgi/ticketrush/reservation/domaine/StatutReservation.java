package fr.esgi.ticketrush.reservation.domaine;

/**
 * Les états de la saga de réservation et de paiement (ADR 0014) :
 * BLOQUEE → PAIEMENT_EN_COURS → CONFIRMEE, ou ANNULEE (paiement refusé), ou EXPIREE (délai dépassé).
 */
public enum StatutReservation {
    /** Places bloquées pour cet acheteur, en attente de paiement, jusqu'à l'expiration. */
    BLOQUEE,
    /** Le prestataire de paiement a été appelé, sa réponse n'est pas encore traitée. */
    PAIEMENT_EN_COURS,
    /** Paiement accepté : places vendues, billets émis. État final. */
    CONFIRMEE,
    /** Paiement refusé : places libérées (compensation). État final. */
    ANNULEE,
    /** Délai dépassé sans paiement : places libérées. État final. */
    EXPIREE;

    public boolean estFinal() {
        return this == CONFIRMEE || this == ANNULEE || this == EXPIREE;
    }
}
