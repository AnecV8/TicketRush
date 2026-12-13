package fr.esgi.ticketrush.passerelle;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Un service arrêté ne répond plus du tout : la connexion reste en attente au lieu d'être refusée.
 * Sans délai de connexion, la passerelle attendait environ 50 s, et ses fils de traitement s'épuisaient
 * au point de bloquer toutes les routes (mesure de Q8). Elle doit répondre 502 en quelques secondes (ADR 0008).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ServiceInjoignableTest {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void configurer(DynamicPropertyRegistry proprietes) {
        // Adresse privée que personne n'utilise : la demande de connexion reste sans réponse.
        proprietes.add("TICKETRUSH_CATALOGUE_URL", () -> "http://10.255.255.1:8080");
        // La consultation du catalogue est publique : aucun jeton n'est vérifié dans ce test.
        proprietes.add("ticketrush.securite.jwk-set-uri", () -> "http://localhost:1/certs");
    }

    @Test
    void serviceQuiNeRepondPas_502_en_quelques_secondes() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        long debut = System.nanoTime();
        HttpResponse<String> reponse = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/catalogue/spectacles"))
                        .timeout(Duration.ofSeconds(20)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        Duration attente = Duration.ofNanos(System.nanoTime() - debut);

        assertThat(reponse.statusCode()).isEqualTo(502);
        assertThat(attente).isLessThan(Duration.ofSeconds(5));
    }
}
