package fr.esgi.ticketrush.reservation.domaine;

/** Réponse du prestataire de paiement, traduite dans le langage de la réservation (couche anticorruption, R8). */
public sealed interface ResultatPaiement {

    /** Le client est débité. */
    record Accepte(String transactionId) implements ResultatPaiement {
    }

    /** Le prestataire refuse le débit (carte refusée…) : réponse définitive. */
    record Refuse(String motif) implements ResultatPaiement {
    }

    /** Pas de réponse exploitable (délai dépassé, erreur 5xx, disjoncteur ouvert) : on peut réessayer plus tard. */
    record Indisponible(String motif) implements ResultatPaiement {
    }
}
