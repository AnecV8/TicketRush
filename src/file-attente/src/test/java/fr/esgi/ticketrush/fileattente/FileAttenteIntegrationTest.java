package fr.esgi.ticketrush.fileattente;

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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import fr.esgi.ticketrush.fileattente.application.Files;
import fr.esgi.ticketrush.fileattente.domaine.Vente;

/** Le service avec un vrai Redis (Testcontainers, même image que docker-compose). Jeton simulé par spring-security-test. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class FileAttenteIntegrationTest {

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4").withExposedPorts(6379);

    @Autowired
    MockMvc mvc;

    @Autowired
    Files files;

    static RequestPostProcessor acheteur(String compte) {
        return jwt().jwt(j -> j.subject(compte)).authorities(new SimpleGrantedAuthority("ROLE_acheteur"));
    }

    UUID vente(Duration ouvertureDansCombienDeTemps) {
        UUID id = UUID.randomUUID();
        files.enregistrerVente(new Vente(id, Instant.now().plus(ouvertureDansCombienDeTemps)));
        return id;
    }

    @Test
    void apres_l_ouverture_les_acheteurs_sont_ranges_par_ordre_d_arrivee() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.etape").value("OUVERTE"))
                .andExpect(jsonPath("$.position").value(1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("bob")))
                .andExpect(jsonPath("$.position").value(2));
        mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("bob")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(2));
    }

    @Test
    void un_compte_qui_entre_plusieurs_fois_garde_une_seule_position() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("robot")));
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("robot")))
                    .andExpect(jsonPath("$.position").value(2));
        }
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("carole")))
                .andExpect(jsonPath("$.position").value(3));
    }

    @Test
    void dans_la_salle_d_attente_la_position_n_est_pas_encore_connue() throws Exception {
        UUID id = vente(Duration.ofMinutes(5));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.etape").value("SALLE_ATTENTE"))
                .andExpect(jsonPath("$.position").doesNotExist());
    }

    @Test
    void trop_tot_409_vente_inconnue_404() throws Exception {
        mvc.perform(post("/api/file-attente/ventes/" + vente(Duration.ofHours(1)) + "/entree").with(acheteur("alice")))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/file-attente/ventes/" + UUID.randomUUID() + "/entree").with(acheteur("alice")))
                .andExpect(status().isNotFound());
    }

    @Test
    void position_sans_etre_entre_404() throws Exception {
        mvc.perform(get("/api/file-attente/ventes/" + vente(Duration.ofMinutes(-1)) + "/position").with(acheteur("alice")))
                .andExpect(status().isNotFound());
    }

    @Test
    void sans_jeton_401_et_organisateur_403() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree")
                        .with(jwt().jwt(j -> j.subject("org")).authorities(new SimpleGrantedAuthority("ROLE_organisateur"))))
                .andExpect(status().isForbidden());
    }
}
