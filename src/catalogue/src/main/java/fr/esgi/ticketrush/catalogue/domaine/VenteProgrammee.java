package fr.esgi.ticketrush.catalogue.domaine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Événement de domaine : la vente d'un spectacle est programmée. Il transporte tout ce dont ont besoin
 * la réservation (places et prix), la file d'attente (ouverture) et l'analytique (organisateur).
 * Contrat publié : contrats/catalogue/VenteProgrammee.v1.schema.json.
 */
public record VenteProgrammee(UUID spectacleId, UUID organisateurId, String titre, String lieu, Instant debut,
                              Instant ouvertureVente, String devise, List<Place> places, Instant programmeeLe) {
}
