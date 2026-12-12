package fr.esgi.ticketrush.catalogue.domaine;

import java.util.UUID;

/** Une place mise en vente : identifiant stable, repère lisible, catégorie et prix en centimes. */
public record Place(UUID placeId, String libelle, String categorie, long prixCentimes) {
}
