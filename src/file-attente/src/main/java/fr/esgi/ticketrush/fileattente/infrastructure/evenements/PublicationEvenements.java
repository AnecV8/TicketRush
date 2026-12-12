package fr.esgi.ticketrush.fileattente.infrastructure.evenements;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import fr.esgi.ticketrush.fileattente.application.EvenementsFile;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publie les événements de la file sur file-attente.evenements, dans l'enveloppe commune (section 8).
 * Clé = spectacleId : les événements d'une même vente restent dans l'ordre. Envoi direct, sans boîte d'envoi :
 * un échec est journalisé, l'acheteur garde sa place (ADR 0010).
 * L'envoi est confié à un fil unique, dans l'ordre : si Redpanda est injoignable, send() peut bloquer jusqu'à
 * max.block.ms, et ni la requête de l'acheteur ni le tour d'admission ne doivent attendre.
 */
@Component
class PublicationEvenements implements EvenementsFile {

    private static final Logger JOURNAL = LoggerFactory.getLogger(PublicationEvenements.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final String topic;
    private final Clock horloge;
    private final ExecutorService envoi = Executors.newSingleThreadExecutor();

    PublicationEvenements(KafkaTemplate<String, String> kafka, JsonMapper json,
                          @Value("${ticketrush.file-attente.topic}") String topic, Clock horloge) {
        this.kafka = kafka;
        this.json = json;
        this.topic = topic;
        this.horloge = horloge;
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
        enveloppe.put("time", horloge.instant().toString());
        enveloppe.put("data", data);
        String message = json.writeValueAsString(enveloppe);
        envoi.execute(() -> {
            try {
                kafka.send(topic, spectacleId.toString(), message)
                        .whenComplete((resultat, erreur) -> {
                            if (erreur != null) {
                                JOURNAL.warn("Événement {} non publié (perdu) : {}", type, erreur.getMessage());
                            }
                        });
            } catch (RuntimeException erreur) {
                JOURNAL.warn("Événement {} non publié (perdu) : {}", type, erreur.getMessage());
            }
        });
    }

    @PreDestroy
    void arreter() {
        envoi.shutdown(); // les événements déjà confiés partent encore avant l'arrêt
    }
}
