package fr.esgi.ticketrush.analytique.domaine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Ce que voit l'organisateur d'un spectacle, à un instant donné (ADR 0007, §4) : totaux, ventes par catégorie
 * et par minute. Deux tableaux égaux ne valent pas un nouvel envoi.
 */
public record Tableau(UUID spectacleId, String titre, long places, long montantCentimes,
                      List<Categorie> parCategorie, List<Minute> parMinute) {

    public Tableau {
        parCategorie = List.copyOf(parCategorie);
        parMinute = List.copyOf(parMinute);
    }

    public record Categorie(String categorie, long places, long montantCentimes) {
    }

    public record Minute(Instant minute, long places, long montantCentimes) {
    }

    /** Totaux calculés à partir des catégories : un seul endroit pour les additions. */
    public static Tableau de(UUID spectacleId, String titre, List<Categorie> parCategorie, List<Minute> parMinute) {
        long places = parCategorie.stream().mapToLong(Categorie::places).sum();
        long montant = parCategorie.stream().mapToLong(Categorie::montantCentimes).sum();
        return new Tableau(spectacleId, titre, places, montant, parCategorie, parMinute);
    }
}
