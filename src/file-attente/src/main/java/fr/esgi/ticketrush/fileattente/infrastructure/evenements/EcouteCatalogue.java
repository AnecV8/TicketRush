package fr.esgi.ticketrush.fileattente.infrastructure.evenements;

import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.fileattente.application.OuvrirLaFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consommateur de catalogue.evenements (R2, Conformiste). Lecteur tolérant (section 8) : il ne lit que les champs
 * utiles de VenteProgrammee, ignore les autres types et les champs inconnus. Un message illisible est journalisé
 * en ERROR puis ignoré : il ne bloque pas les suivants.
 */
@Component
class EcouteCatalogue {

    private static final Logger JOURNAL = LoggerFactory.getLogger(EcouteCatalogue.class);

    private final OuvrirLaFile ouvrir;
    private final JsonMapper json;

    EcouteCatalogue(OuvrirLaFile ouvrir, JsonMapper json) {
        this.ouvrir = ouvrir;
        this.json = json;
    }

    @KafkaListener(topics = "catalogue.evenements")
    void recevoir(String message) {
        try {
            JsonNode evenement = json.readTree(message);
            if (!"VenteProgrammee".equals(evenement.path("type").asString(""))) {
                return;
            }
            JsonNode data = evenement.get("data");
            ouvrir.venteProgrammee(UUID.fromString(data.get("spectacleId").asString()),
                    Instant.parse(data.get("ouvertureVente").asString()));
        } catch (RuntimeException erreur) {
            JOURNAL.error("Événement du catalogue illisible, ignoré : {}", erreur.getMessage());
        }
    }
}
