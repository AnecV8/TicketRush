package fr.esgi.ticketrush.catalogue.domaine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Événement de domaine : la vente d'un spectacle est programmée. Il transporte tout ce dont ont besoin
 * la réservation (places et prix), la file d'attente (ouverture) et l'analytique (organisateur).
 * Contrat publié : contrats/catalogue/VenteProgrammee.v1.schema.json. L'artiste et la salle servent au modèle de
 * lecture du catalogue (CQRS, ADR 0011) : ils ne sont pas publiés, le contrat v1 ne change pas.
 */
public record VenteProgrammee(UUID spectacleId, UUID organisateurId, String titre, String artiste, String salle, String lieu, Instant debut,
                              Instant ouvertureVente, String devise, List<Place> places, Instant programmeeLe) {
}
