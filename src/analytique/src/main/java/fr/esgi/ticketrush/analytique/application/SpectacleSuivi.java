package fr.esgi.ticketrush.analytique.application;

import java.util.UUID;

/** Un spectacle que l'organisateur peut suivre : connu de l'analytique par sa VenteProgrammee. */
public record SpectacleSuivi(UUID spectacleId, String titre) {
}
