package fr.esgi.ticketrush.reservation.application;

import java.util.UUID;

import fr.esgi.ticketrush.reservation.domaine.ResultatPaiement;

/**
 * Port vers le prestataire de paiement (couche anticorruption, carte de contexte R8). L'identifiant de la
 * réservation sert de clé d'idempotence : un débit rejoué n'est jamais facturé deux fois.
 */
public interface PrestatairePaiement {

    ResultatPaiement debiter(UUID reservationId, long montantCentimes, String devise);
}
