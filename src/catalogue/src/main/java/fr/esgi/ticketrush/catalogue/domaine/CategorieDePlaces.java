package fr.esgi.ticketrush.catalogue.domaine;

/** Ce que l'organisateur demande pour une catégorie : son nom, son prix en centimes et son nombre de places. */
public record CategorieDePlaces(String nom, long prixCentimes, int nombrePlaces) {
}
