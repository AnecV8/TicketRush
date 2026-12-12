package fr.esgi.ticketrush.fileattente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.redpanda.RedpandaContainer;

import fr.esgi.ticketrush.fileattente.application.Files;
import fr.esgi.ticketrush.fileattente.domaine.Vente;

/** La file apprend les ventes en lisant VenteProgrammee sur un vrai Redpanda (R2), en lecteur tolérant. */
@SpringBootTest(properties = "ticketrush.file-attente.admission-automatique=false")
@Testcontainers
class EcouteCatalogueIntegrationTest {

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4").withExposedPorts(6379);

    @Container
    @ServiceConnection
    static final RedpandaContainer REDPANDA = new RedpandaContainer("redpandadata/redpanda:v24.2.7");

    @Autowired
    Files files;

    static void publier(String cle, String message) throws Exception {
        Properties config = new Properties();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, REDPANDA.getBootstrapServers());
        try (KafkaProducer<String, String> producteur = new KafkaProducer<>(config, new StringSerializer(), new StringSerializer())) {
            producteur.send(new ProducerRecord<>("catalogue.evenements", cle, message)).get();
        }
    }

    static String venteProgrammee(UUID spectacleId, Instant ouverture) {
        // Champs inconnus de la file (titre, places, champ futur) : ignorés par le lecteur tolérant.
        return """
                {"id": "%s", "type": "VenteProgrammee", "version": 1, "source": "catalogue", "time": "2026-11-20T09:30:00Z",
                 "data": {"spectacleId": "%s", "organisateurId": "%s", "titre": "Concert", "lieu": "Lyon",
                          "debut": "2026-12-20T19:00:00Z", "ouvertureVente": "%s", "devise": "EUR",
                          "places": [], "champAjouteDansUneVersionFuture": true}}
                """.formatted(UUID.randomUUID(), spectacleId, UUID.randomUUID(), ouverture);
    }

    Optional<Vente> attendreLaVente(UUID spectacleId) throws InterruptedException {
        Instant limite = Instant.now().plusSeconds(30);
        while (Instant.now().isBefore(limite)) {
            Optional<Vente> vente = files.vente(spectacleId);
            if (vente.isPresent()) {
                return vente;
            }
            Thread.sleep(200);
        }
        return Optional.empty();
    }

    @Test
    void une_vente_programmee_cree_sa_file_meme_apres_un_message_illisible() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        Instant ouverture = Instant.parse("2026-11-24T18:00:00Z");

        publier("x", "ceci n'est pas du JSON");
        publier("y", "{\"type\": \"AutreEvenement\", \"data\": {}}");
        publier(spectacleId.toString(), venteProgrammee(spectacleId, ouverture));

        assertThat(attendreLaVente(spectacleId)).contains(new Vente(spectacleId, ouverture));
        assertThat(files.ventes()).contains(spectacleId);
    }

    @Test
    void rejouer_l_evenement_ne_change_rien() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        Instant ouverture = Instant.parse("2026-11-25T18:00:00Z");
        publier(spectacleId.toString(), venteProgrammee(spectacleId, ouverture));
        publier(spectacleId.toString(), venteProgrammee(spectacleId, ouverture));

        assertThat(attendreLaVente(spectacleId)).contains(new Vente(spectacleId, ouverture));
        Thread.sleep(Duration.ofSeconds(1));
        assertThat(files.vente(spectacleId)).contains(new Vente(spectacleId, ouverture));
    }
}
