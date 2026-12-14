package fr.esgi.ticketrush.catalogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.redpanda.RedpandaContainer;

import fr.esgi.ticketrush.catalogue.application.ProgrammerSpectacle;
import fr.esgi.ticketrush.catalogue.domaine.CategorieDePlaces;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Scope;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Le service complet, avec un vrai PostgreSQL, un vrai Redis et un vrai Redpanda (Testcontainers, mêmes images que docker-compose).
 * Le jeton est simulé par spring-security-test : sa vérification cryptographique est testée à la passerelle (Q5).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CatalogueIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.4");

    @Container
    @ServiceConnection
    static final RedpandaContainer REDPANDA = new RedpandaContainer("redpandadata/redpanda:v24.2.7");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4").withExposedPorts(6379);

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    ProgrammerSpectacle programmer;

    @Autowired
    JdbcTemplate jdbc;

    static final String ORGANISATEUR = UUID.randomUUID().toString();

    static RequestPostProcessor jetonAvecRole(String role) {
        return jwt().jwt(j -> j.subject(ORGANISATEUR)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    static String demande(Instant ouverture, Instant debut, int places) {
        return """
                {"titre": "Concert de clôture", "artiste": "Orchestre de Paris", "salle": "Accor Arena", "lieu": "Paris", "debut": "%s", "ouvertureVente": "%s", "devise": "EUR",
                 "categories": [{"nom": "fosse", "prixCentimes": 4500, "nombrePlaces": %d},
                                {"nom": "assise", "prixCentimes": 6500, "nombrePlaces": 2}]}
                """.formatted(debut, ouverture, places);
    }

    @Test
    void programmer_enregistre_le_spectacle_et_publie_VenteProgrammee() throws Exception {
        Instant ouverture = Instant.now().plus(Duration.ofDays(3));
        String reponse = mvc.perform(post("/api/catalogue/spectacles").with(jetonAvecRole("organisateur"))
                        .contentType(MediaType.APPLICATION_JSON).content(demande(ouverture, ouverture.plus(Duration.ofDays(30)), 3)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(reponse).get("id").asString();

        // Le modèle de lecture (CQRS) a sa ligne dès la programmation, dans la même transaction.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM spectacle_lecture WHERE id = ?::uuid", Integer.class, id)).isEqualTo(1);

        // Lecture publique, sans jeton : catégories résumées, pas les places une par une.
        mvc.perform(get("/api/catalogue/spectacles/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.titre").value("Concert de clôture"))
                .andExpect(jsonPath("$.artiste").value("Orchestre de Paris"))
                .andExpect(jsonPath("$.salle").value("Accor Arena"))
                .andExpect(jsonPath("$.categories.length()").value(2))
                .andExpect(jsonPath("$.categories[?(@.nom == 'fosse')].nombrePlaces").value(3));
        mvc.perform(get("/api/catalogue/spectacles")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + id + "')]").exists());

        // Recherche par lieu (la salle) et par artiste, sans tenir compte des majuscules.
        mvc.perform(get("/api/catalogue/spectacles").param("lieu", "accor").param("artiste", "ORCHESTRE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == '" + id + "')]").exists());
        mvc.perform(get("/api/catalogue/spectacles").param("artiste", "artiste inconnu"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == '" + id + "')]").doesNotExist());
        mvc.perform(get("/api/catalogue/spectacles").param("date", "20/12/2026")).andExpect(status().isBadRequest());

        // Le relais de la boîte d'envoi publie l'événement, clé = spectacleId, conforme au contrat.
        ConsumerRecord<String, String> message = lireUnMessage(id);
        JsonNode evenement = json.readTree(message.value());
        assertThat(evenement.get("type").asString()).isEqualTo("VenteProgrammee");
        assertThat(evenement.get("source").asString()).isEqualTo("catalogue");
        assertThat(evenement.get("data").get("organisateurId").asString()).isEqualTo(ORGANISATEUR);
        assertThat(evenement.get("data").get("ouvertureVente").asString()).isEqualTo(ouverture.toString());
        assertThat(evenement.get("data").get("places").size()).isEqualTo(5);
    }

    @Test
    void un_acheteur_ne_peut_pas_programmer() throws Exception {
        Instant ouverture = Instant.now().plus(Duration.ofDays(3));
        mvc.perform(post("/api/catalogue/spectacles").with(jetonAvecRole("acheteur"))
                        .contentType(MediaType.APPLICATION_JSON).content(demande(ouverture, ouverture.plus(Duration.ofDays(30)), 3)))
                .andExpect(status().isForbidden());
    }

    @Test
    void sans_jeton_la_programmation_est_refusee() throws Exception {
        Instant ouverture = Instant.now().plus(Duration.ofDays(3));
        mvc.perform(post("/api/catalogue/spectacles")
                        .contentType(MediaType.APPLICATION_JSON).content(demande(ouverture, ouverture.plus(Duration.ofDays(30)), 3)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void une_regle_metier_non_respectee_donne_400_sans_rien_enregistrer() throws Exception {
        Instant ouverture = Instant.now().plus(Duration.ofDays(3));
        mvc.perform(post("/api/catalogue/spectacles").with(jetonAvecRole("organisateur"))
                        .contentType(MediaType.APPLICATION_JSON).content(demande(ouverture, ouverture.minusSeconds(60), 3)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le spectacle doit commencer après l'ouverture de la vente"));
    }

    @Test
    void spectacle_inconnu_404() throws Exception {
        UUID inconnu = UUID.randomUUID();
        mvc.perform(get("/api/catalogue/spectacles/" + inconnu)).andExpect(status().isNotFound());
        // Pas mis en cache : le spectacle sera visible dès sa création.
        assertThat(redis.hasKey("catalogue:spectacle::" + inconnu)).isFalse();
    }

    String programmerUnSpectacle() throws Exception {
        Instant ouverture = Instant.now().plus(Duration.ofDays(3));
        String reponse = mvc.perform(post("/api/catalogue/spectacles").with(jetonAvecRole("organisateur"))
                        .contentType(MediaType.APPLICATION_JSON).content(demande(ouverture, ouverture.plus(Duration.ofDays(30)), 3)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(reponse).get("id").asString();
    }

    @Test
    void la_fiche_est_lue_dans_le_cache_pendant_5_s_au_plus() throws Exception {
        String id = programmerUnSpectacle();
        mvc.perform(get("/api/catalogue/spectacles/" + id)).andExpect(jsonPath("$.titre").value("Concert de clôture"));

        // Modification directe du modèle de lecture : tant que la fiche est en cache, l'ancien titre est servi.
        jdbc.update("UPDATE spectacle_lecture SET titre = ? WHERE id = ?::uuid", "Titre modifié", id);
        mvc.perform(get("/api/catalogue/spectacles/" + id)).andExpect(jsonPath("$.titre").value("Concert de clôture"));

        // La fiche expire au plus 5 s après sa mise en cache (Q14) : la modification devient visible.
        Long ttl = redis.getExpire("catalogue:spectacle::" + id);
        assertThat(ttl).isBetween(1L, 5L);
        redis.delete("catalogue:spectacle::" + id); // simule l'expiration, sans attendre 5 s
        mvc.perform(get("/api/catalogue/spectacles/" + id)).andExpect(jsonPath("$.titre").value("Titre modifié"));
    }

    @Test
    void un_nouveau_spectacle_apparait_tout_de_suite_dans_la_liste() throws Exception {
        mvc.perform(get("/api/catalogue/spectacles")).andExpect(status().isOk()); // liste mise en cache
        String id = programmerUnSpectacle(); // vide la liste en cache
        String liste = mvc.perform(get("/api/catalogue/spectacles")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(liste).contains(id);
    }

    @Test
    void la_boite_envoi_garde_le_contexte_de_trace_de_la_requete() {
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        Span requete = Span.wrap(SpanContext.create(traceId, "00f067aa0ba902b7", TraceFlags.getSampled(), TraceState.getDefault()));
        Instant ouverture = Instant.now().plus(Duration.ofDays(3));
        UUID id;
        try (Scope portee = requete.makeCurrent()) {
            id = programmer.executer(new ProgrammerSpectacle.Demande(UUID.randomUUID(), "Trace", null, null, "Lyon", ouverture.plus(Duration.ofDays(1)),
                    ouverture, "EUR", List.of(new CategorieDePlaces("fosse", 1000, 1))));
        }
        String traceparent = jdbc.queryForObject("SELECT traceparent FROM boite_envoi WHERE cle = ?", String.class, id.toString());
        assertThat(traceparent).isEqualTo("00-" + traceId + "-00f067aa0ba902b7-01");
    }

    private static ConsumerRecord<String, String> lireUnMessage(String cle) {
        Properties config = new Properties();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, REDPANDA.getBootstrapServers());
        config.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (KafkaConsumer<String, String> consommateur = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consommateur.subscribe(List.of("catalogue.evenements"));
            List<ConsumerRecord<String, String>> recus = new ArrayList<>();
            Instant limite = Instant.now().plusSeconds(30);
            while (Instant.now().isBefore(limite)) {
                consommateur.poll(Duration.ofMillis(500)).forEach(recus::add);
                var trouve = recus.stream().filter(r -> cle.equals(r.key())).findFirst();
                if (trouve.isPresent()) {
                    return trouve.get();
                }
            }
        }
        throw new AssertionError("VenteProgrammee non publié en 30 s pour " + cle + " (messages reçus : " + Map.of() + ")");
    }
}
