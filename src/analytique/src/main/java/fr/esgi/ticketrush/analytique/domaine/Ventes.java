package fr.esgi.ticketrush.analytique.domaine;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Sommes des ventes d'un lot, par spectacle et catégorie, et par spectacle et minute (ADR 0007, §2).
 * Une somme ne dépend pas de l'ordre de lecture, et la minute est celle du fait métier ({@code time}),
 * pas celle du traitement : rejouer le flux redonne exactement les mêmes chiffres (Q9).
 */
public final class Ventes {

    public record ParCategorie(UUID spectacleId, String categorie) {
    }

    public record ParMinute(UUID spectacleId, Instant minute) {
    }

    /** Places vendues et chiffre d'affaires en centimes. */
    public record Somme(long places, long montantCentimes) {

        Somme plus(long prixCentimes) {
            return new Somme(places + 1, montantCentimes + prixCentimes);
        }
    }

    private final Map<ParCategorie, Somme> parCategorie = new LinkedHashMap<>();
    private final Map<ParMinute, Somme> parMinute = new LinkedHashMap<>();

    public static Ventes de(Collection<Evenement.VenteConfirmee> ventes) {
        Ventes sommes = new Ventes();
        for (Evenement.VenteConfirmee vente : ventes) {
            Instant minute = vente.time().truncatedTo(ChronoUnit.MINUTES);
            for (Evenement.PlaceVendue place : vente.places()) {
                sommes.parCategorie.merge(new ParCategorie(vente.spectacleId(), place.categorie()),
                        new Somme(1, place.prixCentimes()), (a, b) -> a.plus(place.prixCentimes()));
                sommes.parMinute.merge(new ParMinute(vente.spectacleId(), minute),
                        new Somme(1, place.prixCentimes()), (a, b) -> a.plus(place.prixCentimes()));
            }
        }
        return sommes;
    }

    public Map<ParCategorie, Somme> parCategorie() {
        return Map.copyOf(parCategorie);
    }

    public Map<ParMinute, Somme> parMinute() {
        return Map.copyOf(parMinute);
    }

    public boolean estVide() {
        return parCategorie.isEmpty();
    }
}
