package fr.esgi.ticketrush.reservation.infrastructure.evenements;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.reservation.application.OuvrirVente;
import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consomme catalogue.evenements (carte de contexte R1) : à chaque VenteProgrammee, la réservation crée sa propre
 * copie du stock (ADR 0004 : pas d'appel au catalogue pendant la vente). Lecteur tolérant (section 8) : seuls les
 * champs utiles sont lus, les autres types d'événements sont ignorés. Idempotent : un doublon ne crée rien.
 */
@Component
class EcouteCatalogue {

    private static final Logger JOURNAL = LoggerFactory.getLogger(EcouteCatalogue.class);

    private final OuvrirVente ouvrirVente;
    private final JsonMapper json;

    EcouteCatalogue(OuvrirVente ouvrirVente, JsonMapper json) {
        this.ouvrirVente = ouvrirVente;
        this.json = json;
    }

    @KafkaListener(topics = "${ticketrush.reservation.topics.catalogue}")
    void recevoir(ConsumerRecord<String, String> message) {
        JsonNode enveloppe;
        try {
            enveloppe = json.readTree(message.value());
        } catch (RuntimeException illisible) {
            JOURNAL.error("Message illisible ignoré (partition {}, offset {})", message.partition(), message.offset());
            return;
        }
        if (!"VenteProgrammee".equals(enveloppe.path("type").asString(""))) {
            return;
        }
        JsonNode data = enveloppe.path("data");
        UUID spectacleId = UUID.fromString(data.path("spectacleId").asString());
        List<PlaceReservee> places = new ArrayList<>();
        for (JsonNode place : data.path("places")) {
            places.add(new PlaceReservee(UUID.fromString(place.path("placeId").asString()),
                    place.path("categorie").asString(), place.path("prixCentimes").asLong()));
        }
        boolean nouvelle = ouvrirVente.executer(spectacleId, data.path("devise").asString(), places);
        JOURNAL.info("VenteProgrammee {} : {} places, {}", spectacleId, places.size(), nouvelle ? "stock créé" : "déjà connue");
    }
}
