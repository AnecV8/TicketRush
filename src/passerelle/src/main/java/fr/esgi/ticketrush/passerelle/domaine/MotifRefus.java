package fr.esgi.ticketrush.passerelle.domaine;

/**
 * Raison pour laquelle la passerelle refuse une requête (ADR 0006, Q5, Q13).
 * Seule valeur utilisée comme attribut de la métrique ticketrush.securite.refus : peu de valeurs possibles,
 * donc pas d'explosion du nombre de séries (section 8).
 */
public enum MotifRefus {
    ABSENT("absent"),
    EXPIRE("expire"),
    SIGNATURE("signature"),
    AUDIENCE("audience"),
    AUTRE("autre"),
    // Jeton d'admission (ADR 0006, ADR 0010)
    ADMISSION_ABSENTE("admission_absente"),
    ADMISSION_ILLISIBLE("admission_illisible"),
    ADMISSION_SIGNATURE("admission_signature"),
    ADMISSION_EMETTEUR("admission_emetteur"),
    ADMISSION_EXPIREE("admission_expiree"),
    ADMISSION_AUTRE_COMPTE("admission_autre_compte");

    private final String code;

    MotifRefus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** Déduit le motif du message d'erreur de la vérification du jeton. */
    public static MotifRefus depuis(boolean jetonPresent, String messageErreur) {
        if (!jetonPresent) {
            return ABSENT;
        }
        String message = messageErreur == null ? "" : messageErreur.toLowerCase();
        if (message.contains("expired")) {
            return EXPIRE;
        }
        if (message.contains("audience")) {
            return AUDIENCE;
        }
        if (message.contains("signature") || message.contains("signed jwt rejected") || message.contains("no matching key")) {
            return SIGNATURE;
        }
        return AUTRE;
    }
}
