package fr.esgi.ticketrush.reservation.domaine;

import java.time.Instant;
import java.util.UUID;

/**
 * Fait publié une seule fois, quand la dernière place d'une vente est vendue (contrat StockEpuise.v1).
 * La file d'attente s'en sert pour fermer la file (carte de contexte, R4).
 */
public record StockEpuise(UUID spectacleId, long placesVendues, Instant epuiseLe) {
}
