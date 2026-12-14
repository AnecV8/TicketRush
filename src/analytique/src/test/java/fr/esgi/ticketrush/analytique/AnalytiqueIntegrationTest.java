package fr.esgi.ticketrush.analytique;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.redpanda.RedpandaContainer;

/**
 * Le service complet avec un vrai PostgreSQL et un vrai Redpanda (mêmes images que docker-compose) :
 * les événements des contrats sont lus, comptés une seule fois, un message illisible ne bloque rien (Q9),
 * et le tableau de bord n'est montré qu'à l'organisateur du spectacle (ADR 0007, §4).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AnalytiqueIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.4");

    @Container
    @ServiceConnection
    static final RedpandaContainer REDPANDA = new RedpandaContainer("redpandadata/redpanda:v24.2.7");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MockMvc mvc;

    static void publier(String topic, String cle, String message) throws Exception {
        Properties config = new Properties();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, REDPANDA.getBootstrapServers());
        try (KafkaProducer<String, String> producteur = new KafkaProducer<>(config, new StringSerializer(), new StringSerializer())) {
            producteur.send(new ProducerRecord<>(topic, cle, message)).get();
        }
    }

    static String venteProgrammee(UUID spectacleId, UUID organisateurId) {
        // Champs inconnus de l'analytique (lieu, places, champ futur) : ignorés par le lecteur tolérant.
        return """
                {"id": "%s", "type": "VenteProgrammee", "version": 1, "source": "catalogue", "time": "2026-11-20T09:30:00Z",
                 "data": {"spectacleId": "%s", "organisateurId": "%s", "titre": "Concert de clôture", "lieu": "Lyon",
                          "debut": "2026-12-20T19:00:00Z", "ouvertureVente": "2026-11-24T18:00:00Z", "devise": "EUR",
                          "places": [], "champAjouteDansUneVersionFuture": true}}
                """.formatted(UUID.randomUUID(), spectacleId, organisateurId);
    }

    static String venteConfirmee(UUID id, UUID spectacleId, String time) {
        return """
                {"id": "%s", "type": "VenteConfirmee", "version": 1, "source": "reservation", "time": "%s",
                 "data": {"reservationId": "%s", "spectacleId": "%s", "montantTotalCentimes": 11000, "devise": "EUR",
                          "places": [{"placeId": "%s", "categorie": "fosse", "prixCentimes": 4500},
                                     {"placeId": "%s", "categorie": "assise", "prixCentimes": 6500}]}}
                """.formatted(id, time, UUID.randomUUID(), spectacleId, UUID.randomUUID(), UUID.randomUUID());
    }

    static <T> T attendre(Supplier<T> lecture, Predicate<T> condition) throws InterruptedException {
        Instant limite = Instant.now().plusSeconds(30);
        T valeur = lecture.get();
        while (!condition.test(valeur) && Instant.now().isBefore(limite)) {
            Thread.sleep(200);
            valeur = lecture.get();
        }
        return valeur;
    }

    Map<String, Object> totaux(UUID spectacleId) {
        return jdbc.queryForMap("SELECT coalesce(sum(places), 0) AS places, coalesce(sum(montant_centimes), 0) AS montant "
                + "FROM ventes_par_categorie WHERE spectacle_id = ?", spectacleId);
    }

    @Test
    void les_ventes_sont_comptees_une_seule_fois_par_categorie_et_par_minute() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        UUID organisateurId = UUID.randomUUID();
        UUID vente1 = UUID.randomUUID();
        UUID vente2 = UUID.randomUUID();

        publier("catalogue.evenements", spectacleId.toString(), venteProgrammee(spectacleId, organisateurId));
        publier("reservation.evenements", vente1.toString(), venteConfirmee(vente1, spectacleId, "2026-11-24T18:00:10Z"));
        publier("reservation.evenements", vente1.toString(), venteConfirmee(vente1, spectacleId, "2026-11-24T18:00:10Z")); // doublon
        publier("reservation.evenements", vente2.toString(), venteConfirmee(vente2, spectacleId, "2026-11-24T18:01:30Z"));

        Map<String, Object> totaux = attendre(() -> totaux(spectacleId), t -> ((Number) t.get("places")).longValue() >= 4);
        Thread.sleep(Duration.ofSeconds(2)); // laisse le doublon arriver s'il devait être compté
        totaux = totaux(spectacleId);

        assertThat(((Number) totaux.get("places")).longValue()).isEqualTo(4);
        assertThat(((Number) totaux.get("montant")).longValue()).isEqualTo(22000);
        assertThat(jdbc.queryForList("SELECT minute, places FROM ventes_par_minute WHERE spectacle_id = ? ORDER BY minute",
                spectacleId)).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT organisateur_id FROM spectacle WHERE id = ?", UUID.class, spectacleId))
                .isEqualTo(organisateurId);
    }

    @Test
    void un_message_illisible_est_range_sans_bloquer_les_suivants() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        UUID vente = UUID.randomUUID();
        String sansPrix = """
                {"id": "%s", "type": "VenteConfirmee", "version": 1, "source": "reservation", "time": "2026-11-24T18:00:00Z",
                 "data": {"spectacleId": "%s", "places": [{"categorie": "fosse"}]}}
                """.formatted(UUID.randomUUID(), spectacleId);

        publier("reservation.evenements", "x", "ceci n'est pas du JSON");
        publier("reservation.evenements", "y", sansPrix);
        publier("reservation.evenements", "z", "{\"type\": \"PlaceReservee\", \"data\": {}}");
        publier("reservation.evenements", vente.toString(), venteConfirmee(vente, spectacleId, "2026-11-24T18:02:00Z"));

        Map<String, Object> totaux = attendre(() -> totaux(spectacleId), t -> ((Number) t.get("places")).longValue() >= 2);
        assertThat(((Number) totaux.get("places")).longValue()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT contenu FROM evenement_rejete", String.class))
                .anyMatch(contenu -> contenu.contains("ceci n'est pas du JSON"))
                .anyMatch(contenu -> contenu.contains("\"categorie\": \"fosse\"}"));
    }

    static RequestPostProcessor compte(UUID sub, String role) {
        return jwt().jwt(j -> j.subject(sub.toString()).expiresAt(Instant.now().plusSeconds(300)))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test
    void un_organisateur_ne_liste_que_ses_spectacles() throws Exception {
        UUID organisateurId = UUID.randomUUID();
        UUID sien = UUID.randomUUID();
        UUID autre = UUID.randomUUID();
        publier("catalogue.evenements", sien.toString(), venteProgrammee(sien, organisateurId));
        publier("catalogue.evenements", autre.toString(), venteProgrammee(autre, UUID.randomUUID()));
        attendre(() -> jdbc.queryForObject("SELECT count(*) FROM spectacle WHERE id IN (?, ?)", Long.class, sien, autre),
                n -> n == 2);

        mvc.perform(get("/api/analytique/spectacles").with(compte(organisateurId, "organisateur")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].spectacleId").value(sien.toString()))
                .andExpect(jsonPath("$[0].titre").value("Concert de clôture"));
        mvc.perform(get("/api/analytique/spectacles").with(compte(organisateurId, "acheteur"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/analytique/spectacles")).andExpect(status().isUnauthorized());
    }

    @Test
    void le_tableau_de_bord_suit_les_ventes_et_n_est_montre_qu_a_l_organisateur() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        UUID organisateurId = UUID.randomUUID();
        UUID vente1 = UUID.randomUUID();
        UUID vente2 = UUID.randomUUID();
        String flux = "/api/analytique/spectacles/" + spectacleId + "/flux";

        // Avant la lecture de VenteProgrammee : 404, comme pour un spectacle inconnu.
        mvc.perform(get(flux).with(compte(organisateurId, "organisateur"))).andExpect(status().isNotFound());

        publier("catalogue.evenements", spectacleId.toString(), venteProgrammee(spectacleId, organisateurId));
        publier("reservation.evenements", vente1.toString(), venteConfirmee(vente1, spectacleId, "2026-11-24T18:00:10Z"));
        attendre(() -> totaux(spectacleId), t -> ((Number) t.get("places")).longValue() >= 2);

        MockHttpServletResponse reponse = mvc.perform(get(flux).with(compte(organisateurId, "organisateur")))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(reponse.getContentType()).startsWith("text/event-stream");
        assertThat(reponse.getContentAsString()).contains("event:tableau").contains("\"places\":2");

        // Une nouvelle vente arrive dans le flux déjà ouvert, sans le rouvrir.
        publier("reservation.evenements", vente2.toString(), venteConfirmee(vente2, spectacleId, "2026-11-24T18:01:30Z"));
        String contenu = attendre(() -> contenu(reponse), c -> c.contains("\"places\":4"));
        assertThat(contenu).contains("\"places\":4").contains("\"montantCentimes\":22000");

        // Un autre organisateur : 404 sans dire que le spectacle existe. Un acheteur : 403. Sans jeton : 401.
        mvc.perform(get(flux).with(compte(UUID.randomUUID(), "organisateur"))).andExpect(status().isNotFound());
        mvc.perform(get(flux).with(compte(organisateurId, "acheteur"))).andExpect(status().isForbidden());
        mvc.perform(get(flux)).andExpect(status().isUnauthorized());
    }

    static String mouvementFile(String type, UUID spectacleId, String time, String dataEnPlus) {
        return """
                {"id": "%s", "type": "%s", "version": 1, "source": "file-attente", "time": "%s",
                 "data": {"spectacleId": "%s", "compteId": "%s"%s}}
                """.formatted(UUID.randomUUID(), type, time, spectacleId, UUID.randomUUID(), dataEnPlus);
    }

    @Test
    void la_file_d_attente_apparait_dans_le_tableau_de_bord() throws Exception {
        UUID spectacleId = UUID.randomUUID();
        UUID organisateurId = UUID.randomUUID();
        publier("catalogue.evenements", spectacleId.toString(), venteProgrammee(spectacleId, organisateurId));
        String entree = ", \"rang\": 12, \"salleAttente\": false";
        String admis = ", \"rang\": 1, \"admisJusqua\": \"2026-11-24T18:10:00Z\"";
        for (int i = 0; i < 3; i++) {
            publier("file-attente.evenements", spectacleId.toString(), mouvementFile("AcheteurEntreDansLaFile", spectacleId, "2026-11-24T18:00:0" + i + "Z", entree));
        }
        publier("file-attente.evenements", spectacleId.toString(), mouvementFile("EntreeEnDoubleRamenee", spectacleId, "2026-11-24T18:00:05Z", ""));
        publier("file-attente.evenements", spectacleId.toString(), mouvementFile("AcheteurAdmis", spectacleId, "2026-11-24T18:01:00Z", admis));

        attendre(() -> jdbc.queryForObject("SELECT coalesce(sum(entrees + doublons + admis), 0) FROM file_par_minute WHERE spectacle_id = ?",
                Long.class, spectacleId), n -> n >= 5);
        String contenu = mvc.perform(get("/api/analytique/spectacles/" + spectacleId + "/flux").with(compte(organisateurId, "organisateur")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(contenu).contains("\"entrees\":3").contains("\"doublons\":1").contains("\"admis\":1").contains("\"enAttente\":2");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM file_par_minute WHERE spectacle_id = ?", Long.class, spectacleId)).isEqualTo(2);
    }

    static String contenu(MockHttpServletResponse reponse) {
        try {
            return reponse.getContentAsString();
        } catch (java.io.UnsupportedEncodingException erreur) {
            throw new IllegalStateException(erreur);
        }
    }
}
