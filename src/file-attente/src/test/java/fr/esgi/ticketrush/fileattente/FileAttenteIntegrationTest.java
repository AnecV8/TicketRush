package fr.esgi.ticketrush.fileattente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.SignedJWT;

import fr.esgi.ticketrush.fileattente.application.AdmettreLesSuivants;
import fr.esgi.ticketrush.fileattente.application.EvenementsFile;
import fr.esgi.ticketrush.fileattente.application.Files;
import fr.esgi.ticketrush.fileattente.domaine.Vente;
import tools.jackson.databind.json.JsonMapper;

/** Le service avec un vrai Redis (Testcontainers, même image que docker-compose). Jeton simulé par spring-security-test. */
// Admission déclenchée à la main dans les tests, avec un débit de 2 acheteurs par tour.
// Pas de Redpanda ici : le consommateur Kafka ne démarre pas, et la publication est remplacée par un faux
// (tous deux sont testés avec un vrai Redpanda dans EcouteCatalogueIntegrationTest).
@SpringBootTest(properties = {"ticketrush.file-attente.admission-automatique=false", "ticketrush.file-attente.debit-par-seconde=2",
        "spring.kafka.listener.auto-startup=false", "spring.kafka.admin.auto-create=false"})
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

    @Autowired
    AdmettreLesSuivants admission;

    @Autowired
    JsonMapper json;

    @Autowired
    StringRedisTemplate redis;

    @MockitoBean
    EvenementsFile evenements;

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

    @Test
    void chaque_tour_admet_les_N_premiers_avec_un_jeton_signe() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        for (String compte : new String[] {"alice", "bob", "carole"}) {
            mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur(compte)));
        }

        admission.admettre();

        String reponse = mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("bob")))
                .andExpect(jsonPath("$.jetonAdmission").exists());
        mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("carole")))
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.jetonAdmission").doesNotExist());

        // Le jeton se vérifie avec la clé publique seule, et il est lié au compte et à la vente (ADR 0006).
        SignedJWT jwt = SignedJWT.parse(json.readTree(reponse).get("jetonAdmission").asString());
        ECKey publique = ECKey.parse(new ClassPathResource("admission-test.public.jwk.json").getContentAsString(StandardCharsets.UTF_8));
        assertThat(jwt.verify(new ECDSAVerifier(publique))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("alice");
        assertThat(jwt.getJWTClaimsSet().getStringClaim("vente")).isEqualTo(id.toString());
        assertThat(jwt.getJWTClaimsSet().getJWTID()).isNotBlank();
        assertThat(Duration.between(jwt.getJWTClaimsSet().getIssueTime().toInstant(),
                jwt.getJWTClaimsSet().getExpirationTime().toInstant())).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void un_acheteur_admis_qui_revient_garde_son_jeton_sans_repasser_dans_la_file() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));
        admission.admettre();
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")))
                .andExpect(jsonPath("$.jetonAdmission").exists())
                .andExpect(jsonPath("$.position").doesNotExist());
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("bob")))
                .andExpect(jsonPath("$.position").value(1));
    }

    @Test
    void pendant_un_tour_d_admission_l_acheteur_qui_revient_recoit_son_jeton_sans_perdre_sa_place() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("bob")));
        // État au milieu d'un tour : le jeton d'Alice est enregistré, mais elle n'est pas encore retirée de la file.
        files.admettre(id, "alice", "jeton-de-test", Duration.ofMinutes(10));

        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")))
                .andExpect(jsonPath("$.jetonAdmission").value("jeton-de-test"))
                .andExpect(jsonPath("$.position").doesNotExist());
        // Alice n'a pas été remise en fin de file : Bob reste 2e, derrière elle.
        mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("bob")))
                .andExpect(jsonPath("$.position").value(2));
    }

    @Test
    void chaque_fait_de_la_file_est_publie_avec_le_rang() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));
        verify(evenements).acheteurEntre(eq(id), eq("alice"), eq(1.0), eq(false), any());

        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));
        verify(evenements).entreeEnDouble(eq(id), eq("alice"), any());

        admission.admettre();
        verify(evenements).acheteurAdmis(eq(id), eq("alice"), eq(1.0), any(), any());
    }

    @Test
    void un_tour_ne_commence_pas_tant_qu_un_autre_tour_tient_le_verrou() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));

        // Un autre tour (autre instance, ou tour précédent encore en cours) tient le verrou : personne n'est admis deux fois.
        // (On vérifie Alice elle-même : admettre() parcourt aussi les ventes laissées par les autres tests.)
        assertThat(files.prendreLeTourAdmission(id, Duration.ofSeconds(10))).isTrue();
        admission.admettre();
        assertThat(files.jetonAdmission(id, "alice")).isEmpty();

        files.rendreLeTourAdmission(id);
        admission.admettre();
        assertThat(files.jetonAdmission(id, "alice")).isPresent();
        // Le verrou a été rendu à la fin du tour : le tour suivant peut le prendre.
        assertThat(files.prendreLeTourAdmission(id, Duration.ofSeconds(10))).isTrue();
        files.rendreLeTourAdmission(id);
    }

    @Test
    void une_instance_ne_rend_pas_le_verrou_repris_par_une_autre() {
        UUID id = UUID.randomUUID();
        // Notre tour a dépassé la durée du verrou, et une autre instance l'a repris (sa propre valeur).
        redis.opsForValue().set("tour:" + id, "autre-instance", Duration.ofSeconds(10));

        files.rendreLeTourAdmission(id);

        assertThat(redis.opsForValue().get("tour:" + id)).isEqualTo("autre-instance");
        redis.delete("tour:" + id);
    }

    @Test
    void personne_n_est_admis_avant_l_ouverture() throws Exception {
        UUID id = vente(Duration.ofMinutes(5));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));
        admission.admettre();
        mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("alice")))
                .andExpect(jsonPath("$.etape").value("SALLE_ATTENTE"))
                .andExpect(jsonPath("$.jetonAdmission").doesNotExist());
    }

    @Test
    void stock_epuise_plus_d_admission_ni_d_entree() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("alice")));

        files.marquerStockEpuise(id);
        admission.admettre();

        // Alice attendait : elle n'est pas admise, et elle apprend que c'est complet.
        assertThat(files.jetonAdmission(id, "alice")).isEmpty();
        mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.etape").value("FERMEE"))
                .andExpect(jsonPath("$.position").doesNotExist());
        // Bob arrive après : il n'entre pas dans la file.
        mvc.perform(post("/api/file-attente/ventes/" + id + "/entree").with(acheteur("bob")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.etape").value("FERMEE"));
        assertThat(files.position(id, "bob")).isEmpty();
    }

    @Test
    void stock_epuise_un_acheteur_deja_admis_garde_son_jeton() throws Exception {
        UUID id = vente(Duration.ofMinutes(-1));
        files.admettre(id, "alice", "jeton-de-test", Duration.ofMinutes(10));
        files.marquerStockEpuise(id);

        mvc.perform(get("/api/file-attente/ventes/" + id + "/position").with(acheteur("alice")))
                .andExpect(jsonPath("$.etape").value("FERMEE"))
                .andExpect(jsonPath("$.jetonAdmission").value("jeton-de-test"));
    }
}
