package fr.esgi.ticketrush.fileattente.application;

import java.util.UUID;

/** Aucune vente programmée pour ce spectacle : la file n'existe pas. */
public class VenteInconnue extends RuntimeException {

    public VenteInconnue(UUID spectacleId) {
        super("Aucune vente programmée pour le spectacle " + spectacleId);
    }
}
