package fr.esgi.ticketrush.fileattente.domaine;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Une vente vue par la file d'attente : son heure d'ouverture (R2) et si tout est vendu (R4).
 * Règles de l'ADR 0010 : la salle d'attente ouvre 15 minutes avant ; les acheteurs arrivés avant l'ouverture
 * sont tirés au sort (H1), ceux arrivés après sont rangés par ordre d'arrivée (Q12).
 * Quand tout est vendu, la file est fermée : plus d'entrée ni d'admission.
 */
public record Vente(UUID spectacleId, Instant ouvertureVente, boolean stockEpuise) {

    public static final Duration SALLE_OUVERTE_AVANT = Duration.ofMinutes(15);

    public enum Etape { TROP_TOT, SALLE_ATTENTE, OUVERTE, FERMEE }

    /** Une vente qui vient d'être programmée : il reste des places. */
    public Vente(UUID spectacleId, Instant ouvertureVente) {
        this(spectacleId, ouvertureVente, false);
    }

    public Etape etape(Instant maintenant) {
        if (stockEpuise) {
            return Etape.FERMEE;
        }
        if (maintenant.isBefore(ouvertureVente.minus(SALLE_OUVERTE_AVANT))) {
            return Etape.TROP_TOT;
        }
        return maintenant.isBefore(ouvertureVente) ? Etape.SALLE_ATTENTE : Etape.OUVERTE;
    }

    /**
     * Rang d'un nouvel arrivant dans la file (plus petit = admis plus tôt).
     * Avant l'ouverture : un tirage entre 0 et 1, donc devant tous ceux arrivés après l'ouverture.
     * Après l'ouverture : son numéro d'arrivée (1, 2, 3…).
     */
    public double rang(Instant maintenant, long numeroArrivee, double tirage) {
        return switch (etape(maintenant)) {
            case TROP_TOT -> throw new EntreeRefusee("La salle d'attente ouvre 15 minutes avant la vente, à "
                    + ouvertureVente.minus(SALLE_OUVERTE_AVANT));
            case SALLE_ATTENTE -> tirage;
            case OUVERTE -> numeroArrivee;
            case FERMEE -> throw new EntreeRefusee("Toutes les places sont vendues : la file est fermée");
        };
    }

    /** Temps d'attente affiché : la file admet N acheteurs par seconde, donc position / N secondes, arrondi au-dessus. */
    public static Duration attenteEstimee(long position, int debitParSeconde) {
        return Duration.ofSeconds((position + debitParSeconde - 1) / debitParSeconde);
    }
}
