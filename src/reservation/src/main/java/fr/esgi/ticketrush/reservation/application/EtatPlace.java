package fr.esgi.ticketrush.reservation.application;

import java.util.UUID;

/** Une place du plan de salle, telle que l'acheteur la voit : libre ou non (qui la détient n'est jamais montré). */
public record EtatPlace(UUID placeId, String categorie, long prixCentimes, boolean libre) {
}
