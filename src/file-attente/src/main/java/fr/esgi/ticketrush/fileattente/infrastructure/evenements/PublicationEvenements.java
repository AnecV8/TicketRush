package fr.esgi.ticketrush.fileattente.infrastructure.evenements;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.fileattente.application.EvenementsFile;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publie les événements de la file sur file-attente.evenements, dans l'enveloppe commune (section 8).
 * Clé = spectacleId : les événements d'une même vente restent dans l'ordre. Envoi direct, sans attendre
 * la réponse de Redpanda : un échec est journalisé, l'acheteur garde sa place (ADR 0010).
 */
@Component
class PublicationEvenements implements EvenementsFile {

    private static final Logger JOURNAL = LoggerFactory.getLogger(PublicationEvenements.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final String topic;

    PublicationEvenements(KafkaTemplate<String, String> kafka, JsonMapper json,
                          @Value("${ticketrush.file-attente.topic}") String topic) {
        this.kafka = kafka;
        this.json = json;
        this.topic = topic;
    }

    @Override
    public void acheteurEntre(UUID spectacleId, String compte, double rang, boolean salleAttente) {
        publier("AcheteurEntreDansLaFile", spectacleId, Map.of(
                "spectacleId", spectacleId.toString(), "compteId", compte, "rang", rang, "salleAttente", salleAttente));
    }

    @Override
    public void entreeEnDouble(UUID spectacleId, String compte) {
        publier("EntreeEnDoubleRamenee", spectacleId, Map.of("spectacleId", spectacleId.toString(), "compteId", compte));
    }

    @Override
    public void acheteurAdmis(UUID spectacleId, String compte, double rang, Instant admisJusqua) {
        publier("AcheteurAdmis", spectacleId, Map.of(
                "spectacleId", spectacleId.toString(), "compteId", compte, "rang", rang, "admisJusqua", admisJusqua.toString()));
    }

    private void publier(String type, UUID spectacleId, Map<String, Object> data) {
        Map<String, Object> enveloppe = new LinkedHashMap<>();
        enveloppe.put("id", UUID.randomUUID().toString());
        enveloppe.put("type", type);
        enveloppe.put("version", 1);
        enveloppe.put("source", "file-attente");
        enveloppe.put("time", Instant.now().toString());
        enveloppe.put("data", data);
        try {
            kafka.send(topic, spectacleId.toString(), json.writeValueAsString(enveloppe))
                    .whenComplete((resultat, erreur) -> {
                        if (erreur != null) {
                            JOURNAL.warn("Événement {} non publié (perdu) : {}", type, erreur.getMessage());
                        }
                    });
        } catch (RuntimeException erreur) {
            JOURNAL.warn("Événement {} non publié (perdu) : {}", type, erreur.getMessage());
        }
    }
}
