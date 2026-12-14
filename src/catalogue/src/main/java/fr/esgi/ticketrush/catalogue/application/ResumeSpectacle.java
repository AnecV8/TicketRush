package fr.esgi.ticketrush.catalogue.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Vue de lecture d'un spectacle : ses catégories avec leur prix et leur nombre de places, sans le détail des places. */
public record ResumeSpectacle(UUID id, String titre, String artiste, String salle, String lieu, Instant debut, Instant ouvertureVente, String devise,
                              List<Categorie> categories) {

    public record Categorie(String nom, long prixCentimes, int nombrePlaces) {
    }
}
