package fr.esgi.ticketrush.analytique.domaine;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Entrées, entrées en double et admissions d'un lot, par spectacle et par minute du fait métier ({@code time})
 * (ADR 0007, §2). Comme pour les ventes, ce sont des sommes : l'ordre de lecture ne change rien (Q9).
 */
public final class MouvementsFile {

    public record ParMinute(UUID spectacleId, Instant minute) {
    }

    public record Compteurs(long entrees, long doublons, long admis) {

        static final Compteurs ZERO = new Compteurs(0, 0, 0);

        Compteurs plus(Evenement.MouvementFile mouvement) {
            return switch (mouvement) {
                case Evenement.AcheteurEntre entre -> new Compteurs(entrees + 1, doublons, admis);
                case Evenement.EntreeEnDouble doublon -> new Compteurs(entrees, doublons + 1, admis);
                case Evenement.AcheteurAdmis admission -> new Compteurs(entrees, doublons, admis + 1);
            };
        }
    }

    private final Map<ParMinute, Compteurs> parMinute = new LinkedHashMap<>();

    public static MouvementsFile de(Collection<? extends Evenement.MouvementFile> mouvements) {
        MouvementsFile sommes = new MouvementsFile();
        for (Evenement.MouvementFile mouvement : mouvements) {
            ParMinute cle = new ParMinute(mouvement.spectacleId(), mouvement.time().truncatedTo(ChronoUnit.MINUTES));
            sommes.parMinute.put(cle, sommes.parMinute.getOrDefault(cle, Compteurs.ZERO).plus(mouvement));
        }
        return sommes;
    }

    public Map<ParMinute, Compteurs> parMinute() {
        return Map.copyOf(parMinute);
    }

    public boolean estVide() {
        return parMinute.isEmpty();
    }
}
