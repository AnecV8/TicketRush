package fr.esgi.ticketrush.analytique.domaine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Les faits utiles à l'analytique, lus sur les topics des autres contextes (ADR 0007, R5, R6 et R9).
 * Chaque fait garde l'identifiant de son enveloppe (pour écarter les doublons) et son heure métier ({@code time}).
 */
public sealed interface Evenement {

    UUID id();

    Instant time();

    /** Un spectacle mis en vente au catalogue (R9) : l'analytique n'en garde que l'organisateur et le titre. */
    record VenteProgrammee(UUID id, Instant time, UUID spectacleId, UUID organisateurId, String titre) implements Evenement {
    }

    /** Des places vendues par la réservation (R5). */
    record VenteConfirmee(UUID id, Instant time, UUID spectacleId, List<PlaceVendue> places) implements Evenement {

        public VenteConfirmee {
            places = List.copyOf(places);
        }
    }

    record PlaceVendue(String categorie, long prixCentimes) {
    }

    /**
     * Un mouvement dans la file d'attente d'un spectacle (R6). L'analytique n'en garde que le spectacle et l'heure :
     * le compte de l'acheteur et son rang ne lui servent pas, elle ne les stocke donc pas.
     */
    sealed interface MouvementFile extends Evenement {

        UUID spectacleId();
    }

    /** Un acheteur a pris place dans la file, pour la première fois. */
    record AcheteurEntre(UUID id, Instant time, UUID spectacleId) implements MouvementFile {
    }

    /** Un compte déjà dans la file a demandé à y entrer de nouveau (autre onglet, robot). */
    record EntreeEnDouble(UUID id, Instant time, UUID spectacleId) implements MouvementFile {
    }

    /** Un acheteur a quitté la file avec son jeton d'admission. */
    record AcheteurAdmis(UUID id, Instant time, UUID spectacleId) implements MouvementFile {
    }
}
