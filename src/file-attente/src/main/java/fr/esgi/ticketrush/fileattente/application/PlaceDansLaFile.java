package fr.esgi.ticketrush.fileattente.application;

import java.time.Duration;

import fr.esgi.ticketrush.fileattente.domaine.Vente;

/**
 * Ce que voit l'acheteur. Avant l'ouverture, la position n'est pas encore connue (tirage au sort à l'ouverture) :
 * position et attente sont alors nulles.
 */
public record PlaceDansLaFile(Vente.Etape etape, Long position, Duration attenteEstimee) {
}
