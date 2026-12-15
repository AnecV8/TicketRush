package fr.esgi.ticketrush.fileattente.infrastructure.evenements;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.fileattente.application.FermerLaFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consommateur de reservation.evenements (R4, Conformiste), sur le modèle d'EcouteCatalogue : il ne lit que
 * StockEpuise et ignore les autres types (VenteConfirmee). Un message illisible est journalisé puis ignoré.
 */
@Component
class EcouteReservation {

    private static final Logger JOURNAL = LoggerFactory.getLogger(EcouteReservation.class);

    private final FermerLaFile fermer;
    private final JsonMapper json;

    EcouteReservation(FermerLaFile fermer, JsonMapper json) {
        this.fermer = fermer;
        this.json = json;
    }

    @KafkaListener(topics = "reservation.evenements")
    void recevoir(String message) {
        try {
            JsonNode evenement = json.readTree(message);
            if (!"StockEpuise".equals(evenement.path("type").asString(""))) {
                return;
            }
            UUID spectacleId = UUID.fromString(evenement.get("data").get("spectacleId").asString());
            fermer.stockEpuise(spectacleId);
            JOURNAL.info("Stock épuisé : file fermée pour le spectacle {}", spectacleId);
        } catch (RuntimeException erreur) {
            JOURNAL.error("Événement de la réservation illisible, ignoré : {}", erreur.getMessage());
        }
    }
}
