package fr.esgi.ticketrush.passerelle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

/**
 * Scénario Q5 : une requête de réservation sans jeton valide est refusée par la passerelle (401)
 * avant d'atteindre le service. Mesure : 100 % des requêtes refusées, 0 requête reçue par le service.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ScenarioQ5Test {

    private static final String EMETTEUR = "http://keycloak-de-test/realms/ticketrush";
    private static final RSAKey CLE_KEYCLOAK = genererCle("cle-keycloak");
    private static final RSAKey AUTRE_CLE = genererCle("cle-pirate");
    /** Clé de la file d'attente (la passerelle n'en reçoit que la partie publique) et une clé pirate. */
    private static final ECKey CLE_FILE = genererCleFile("cle-file");
    private static final ECKey AUTRE_CLE_FILE = genererCleFile("cle-file-pirate");
    private static final String COMPTE = UUID.randomUUID().toString();

    /** Faux Keycloak (clés publiques) et faux services (ils comptent ce qu'ils reçoivent). */
    private static final HttpServer FAUX_SERVEUR = demarrerFauxServeur();
    private static final AtomicInteger REQUETES_RECUES = new AtomicInteger();
    private static final AtomicReference<String> DERNIER_ENTETE_AUTORISATION = new AtomicReference<>();
    private static final AtomicReference<String> DERNIER_JETON_ADMISSION = new AtomicReference<>();

    @LocalServerPort
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void configurer(DynamicPropertyRegistry proprietes) {
        String adresse = "http://localhost:" + FAUX_SERVEUR.getAddress().getPort();
        proprietes.add("ticketrush.securite.jwk-set-uri", () -> adresse + "/certs");
        proprietes.add("ticketrush.securite.emetteur", () -> EMETTEUR);
        proprietes.add("ticketrush.securite.cle-admission-publique", () -> fichierClePublique(CLE_FILE));
        for (String service : new String[] {"CATALOGUE", "FILE_ATTENTE", "RESERVATION"}) {
            proprietes.add("TICKETRUSH_" + service + "_URL", () -> adresse);
        }
        // L'analytique pointe vers un port fermé : elle joue le rôle d'un service en panne.
        proprietes.add("TICKETRUSH_ANALYTIQUE_URL", () -> "http://localhost:1");
    }

    @BeforeEach
    void remettreAZero() {
        REQUETES_RECUES.set(0);
        DERNIER_ENTETE_AUTORISATION.set(null);
        DERNIER_JETON_ADMISSION.set(null);
    }

    @AfterAll
    static void arreter() {
        FAUX_SERVEUR.stop(0);
    }

    @Test
    void sansJeton_refusee_et_service_non_appele() throws Exception {
        assertThat(reserver(null).statusCode()).isEqualTo(401);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonExpire_refuse() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().minusSeconds(60));
        assertThat(reserver(jeton).statusCode()).isEqualTo(401);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonSigneParUneAutreCle_refuse() throws Exception {
        String jeton = jeton(AUTRE_CLE, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        assertThat(reserver(jeton).statusCode()).isEqualTo(401);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonPourUneAutreAudience_refuse() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "autre-api", Instant.now().plusSeconds(300));
        assertThat(reserver(jeton).statusCode()).isEqualTo(401);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonDUnAutreEmetteur_refuse() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, "http://faux-emetteur/realms/ticketrush", "ticketrush-api", Instant.now().plusSeconds(300));
        assertThat(reserver(jeton).statusCode()).isEqualTo(401);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonValide_transmis_au_service_avec_le_jeton() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        String admission = admission(CLE_FILE, COMPTE, Instant.now().plusSeconds(600));
        assertThat(reserver(jeton, admission).statusCode()).isEqualTo(200);
        assertThat(REQUETES_RECUES).hasValue(1);
        // Le service reçoit les deux jetons pour les vérifier à son tour (défense en profondeur, ADR 0006).
        assertThat(DERNIER_ENTETE_AUTORISATION.get()).isEqualTo("Bearer " + jeton);
        assertThat(DERNIER_JETON_ADMISSION.get()).isEqualTo(admission);
    }

    // --- Jeton d'admission (ADR 0006, ADR 0010) : sans lui, pas de réservation (Q12, Q13) ---

    @Test
    void sansJetonAdmission_refusee_403_et_service_non_appele() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        HttpResponse<String> reponse = reserver(jeton, null);
        assertThat(reponse.statusCode()).isEqualTo(403);
        assertThat(reponse.body()).contains("file d'attente");
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonAdmissionExpire_refuse() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        assertThat(reserver(jeton, admission(CLE_FILE, COMPTE, Instant.now().minusSeconds(60))).statusCode()).isEqualTo(403);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonAdmissionFabriqueSansLaCleDeLaFile_refuse() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        assertThat(reserver(jeton, admission(AUTRE_CLE_FILE, COMPTE, Instant.now().plusSeconds(600))).statusCode()).isEqualTo(403);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void jetonAdmissionDUnAutreCompte_refuse() throws Exception {
        // Rejeu : un robot présente le jeton d'admission obtenu par un autre compte (Q13).
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        assertThat(reserver(jeton, admission(CLE_FILE, "un-autre-compte", Instant.now().plusSeconds(600))).statusCode()).isEqualTo(403);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void cheminEncode_ne_contourne_pas_le_jeton_admission() throws Exception {
        // %72 = « r » : la route décode le chemin, le filtre doit faire de même (trouvé en relecture par Mariam).
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        HttpResponse<String> reponse = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/%72eservations"))
                        .header("Authorization", "Bearer " + jeton)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(reponse.statusCode()).isEqualTo(403);
        assertThat(REQUETES_RECUES).hasValue(0);
    }

    @Test
    void lectureDesReservations_sans_jeton_admission() throws Exception {
        // Consulter ses réservations ne demande pas de passer par la file : seule la réservation l'exige.
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        HttpResponse<String> reponse = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/reservations/mes-reservations"))
                        .header("Authorization", "Bearer " + jeton).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(reponse.statusCode()).isEqualTo(200);
        assertThat(REQUETES_RECUES).hasValue(1);
    }

    @Test
    void lectureDuCatalogue_publique() throws Exception {
        HttpResponse<String> reponse = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/catalogue/spectacles")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(reponse.statusCode()).isEqualTo(200);
        assertThat(REQUETES_RECUES).hasValue(1);
    }

    @Test
    void serviceEnPanne_502_sans_adresse_interne() throws Exception {
        String jeton = jeton(CLE_KEYCLOAK, EMETTEUR, "ticketrush-api", Instant.now().plusSeconds(300));
        HttpResponse<String> reponse = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/analytique/tableau"))
                        .header("Authorization", "Bearer " + jeton).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(reponse.statusCode()).isEqualTo(502);
        assertThat(reponse.body()).contains("Service indisponible").doesNotContain("localhost:1");
    }

    private HttpResponse<String> reserver(String jeton) throws IOException, InterruptedException {
        return reserver(jeton, null);
    }

    private HttpResponse<String> reserver(String jeton, String admission) throws IOException, InterruptedException {
        HttpRequest.Builder requete = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/reservations"))
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .header("Content-Type", "application/json");
        if (jeton != null) {
            requete.header("Authorization", "Bearer " + jeton);
        }
        if (admission != null) {
            requete.header("Jeton-Admission", admission);
        }
        return client.send(requete.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Jeton d'admission tel que l'émet la file d'attente (ADR 0010). */
    private static String admission(ECKey cle, String compte, Instant expiration) throws JOSEException {
        JWTClaimsSet contenu = new JWTClaimsSet.Builder()
                .issuer("file-attente")
                .subject(compte)
                .claim("vente", "spectacle-1")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(expiration.minusSeconds(600)))
                .expirationTime(Date.from(expiration))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(cle.getKeyID()).build(), contenu);
        jwt.sign(new ECDSASigner(cle));
        return jwt.serialize();
    }

    private static ECKey genererCleFile(String identifiant) {
        try {
            return new ECKeyGenerator(Curve.P_256).keyID(identifiant).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** La passerelle lit la clé publique de la file dans un fichier, comme en production : on lui en donne un. */
    private static String fichierClePublique(ECKey cle) {
        try {
            Path fichier = Files.createTempFile("admission", ".jwk.json");
            Files.writeString(fichier, cle.toPublicJWK().toJSONString());
            fichier.toFile().deleteOnExit();
            return "file:" + fichier.toAbsolutePath();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String jeton(RSAKey cle, String emetteur, String audience, Instant expiration) throws JOSEException {
        JWTClaimsSet contenu = new JWTClaimsSet.Builder()
                .issuer(emetteur)
                .audience(audience)
                .subject(COMPTE)
                .issueTime(Date.from(expiration.minusSeconds(300)))
                .expirationTime(Date.from(expiration))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(cle.getKeyID()).build(), contenu);
        jwt.sign(new RSASSASigner(cle));
        return jwt.serialize();
    }

    private static RSAKey genererCle(String identifiant) {
        try {
            return new RSAKeyGenerator(2048).keyID(identifiant).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer demarrerFauxServeur() {
        try {
            HttpServer serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            byte[] cles = new JWKSet(CLE_KEYCLOAK.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            serveur.createContext("/certs", echange -> {
                echange.getResponseHeaders().add("Content-Type", "application/json");
                echange.sendResponseHeaders(200, cles.length);
                echange.getResponseBody().write(cles);
                echange.close();
            });
            serveur.createContext("/api", echange -> {
                REQUETES_RECUES.incrementAndGet();
                DERNIER_ENTETE_AUTORISATION.set(echange.getRequestHeaders().getFirst("Authorization"));
                DERNIER_JETON_ADMISSION.set(echange.getRequestHeaders().getFirst("Jeton-Admission"));
                byte[] corps = "ok".getBytes(StandardCharsets.UTF_8);
                echange.sendResponseHeaders(200, corps.length);
                echange.getResponseBody().write(corps);
                echange.close();
            });
            serveur.start();
            return serveur;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
