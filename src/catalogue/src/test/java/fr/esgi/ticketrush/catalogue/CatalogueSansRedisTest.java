package fr.esgi.ticketrush.catalogue;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.redpanda.RedpandaContainer;

import tools.jackson.databind.json.JsonMapper;

/** Redis en panne (port fermé) : le catalogue lit PostgreSQL et répond quand même (ADR 0011). */
@SpringBootTest(properties = {"spring.data.redis.host=localhost", "spring.data.redis.port=1"})
@AutoConfigureMockMvc
@Testcontainers
class CatalogueSansRedisTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.4");

    @Container
    @ServiceConnection
    static final RedpandaContainer REDPANDA = new RedpandaContainer("redpandadata/redpanda:v24.2.7");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Test
    void sans_redis_le_catalogue_repond_depuis_postgresql() throws Exception {
        Instant ouverture = Instant.now().plus(Duration.ofDays(3));
        String demande = CatalogueIntegrationTest.demande(ouverture, ouverture.plus(Duration.ofDays(30)), 3);
        String reponse = mvc.perform(post("/api/catalogue/spectacles")
                        .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))
                                .authorities(new SimpleGrantedAuthority("ROLE_organisateur")))
                        .contentType(MediaType.APPLICATION_JSON).content(demande))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(reponse).get("id").asString();

        mvc.perform(get("/api/catalogue/spectacles/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.titre").value("Concert de clôture"));
        mvc.perform(get("/api/catalogue/spectacles")).andExpect(status().isOk());
    }
}
