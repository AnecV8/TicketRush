package fr.esgi.ticketrush.fileattente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.redpanda.RedpandaContainer;

import fr.esgi.ticketrush.fileattente.application.EntrerDansLaFile;
import fr.esgi.ticketrush.fileattente.application.Files;
import fr.esgi.ticketrush.fileattente.domaine.Vente;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Avec un vrai Redpanda : la file apprend les ventes en lisant VenteProgrammee (R2), en lecteur tolérant,
 * se ferme en lisant StockEpuise (R4), et publie ses propres événements sur file-attente.evenements (R6).
 */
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

    @Autowired
    EntrerDansLaFile entree;

    @Autowired
    JsonMapper json;

    static void publier(String cle, String message) throws Exception {
        publier("catalogue.evenements", cle, message);
    }

    static void publier(String topic, String cle, String message) throws Exception {
        Properties config = new Properties();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, REDPANDA.getBootstrapServers());
        try (KafkaProducer<String, String> producteur = new KafkaProducer<>(config, new StringSerializer(), new StringSerializer())) {
            producteur.send(new ProducerRecord<>(topic, cle, message)).get();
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

    @Test
    void stock_epuise_ferme_la_file_et_relire_la_vente_ne_la_rouvre_pas() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        UUID autreVente = UUID.randomUUID();
        Instant ouverture = Instant.parse("2026-11-24T18:00:00Z");
        files.enregistrerVente(new Vente(spectacleId, ouverture));
        files.enregistrerVente(new Vente(autreVente, ouverture));

        // Même clé, donc même partition : ces messages sont lus dans cet ordre, StockEpuise en dernier.
        String cle = spectacleId.toString();
        publier("reservation.evenements", cle, "ceci n'est pas du JSON");
        publier("reservation.evenements", cle, evenementReservation("VenteConfirmee", autreVente));
        publier("reservation.evenements", cle, evenementReservation("StockEpuise", spectacleId));

        Instant limite = Instant.now().plusSeconds(30);
        while (!files.vente(spectacleId).orElseThrow().stockEpuise() && Instant.now().isBefore(limite)) {
            Thread.sleep(200);
        }
        assertThat(files.vente(spectacleId)).contains(new Vente(spectacleId, ouverture, true));
        assertThat(files.vente(autreVente)).contains(new Vente(autreVente, ouverture)); // VenteConfirmee ne ferme rien

        files.enregistrerVente(new Vente(spectacleId, ouverture)); // VenteProgrammee relu
        assertThat(files.vente(spectacleId).orElseThrow().stockEpuise()).isTrue();
    }

    static String evenementReservation(String type, UUID spectacleId) {
        return """
                {"id": "%s", "type": "%s", "version": 1, "source": "reservation", "time": "2026-12-16T18:04:12Z",
                 "data": {"spectacleId": "%s", "placesVendues": 5000}}
                """.formatted(UUID.randomUUID(), type, spectacleId);
    }

    @Test
    void l_entree_dans_la_file_est_publiee_dans_l_enveloppe_commune() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        String compte = UUID.randomUUID().toString();
        files.enregistrerVente(new Vente(spectacleId, Instant.now().minusSeconds(60)));

        entree.entrer(spectacleId, compte);

        JsonNode evenement = lireEvenement(spectacleId.toString());
        assertThat(evenement.get("type").asString()).isEqualTo("AcheteurEntreDansLaFile");
        assertThat(evenement.get("version").asInt()).isEqualTo(1);
        assertThat(evenement.get("source").asString()).isEqualTo("file-attente");
        assertThat(evenement.get("data").get("compteId").asString()).isEqualTo(compte);
        assertThat(evenement.get("data").get("rang").asDouble()).isEqualTo(1.0);
        assertThat(evenement.get("data").get("salleAttente").asBoolean()).isFalse();
    }

    /** Lit file-attente.evenements jusqu'à trouver le message de cette clé (30 s au plus). */
    JsonNode lireEvenement(String cle) {
        Properties config = new Properties();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, REDPANDA.getBootstrapServers());
        config.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (KafkaConsumer<String, String> consommateur = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consommateur.subscribe(List.of("file-attente.evenements"));
            Instant limite = Instant.now().plusSeconds(30);
            while (Instant.now().isBefore(limite)) {
                for (ConsumerRecord<String, String> message : consommateur.poll(Duration.ofMillis(500))) {
                    if (cle.equals(message.key())) {
                        return json.readTree(message.value());
                    }
                }
            }
        }
        throw new AssertionError("Aucun événement publié pour " + cle);
    }
}
