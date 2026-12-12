package fr.esgi.ticketrush.fileattente.infrastructure.evenements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import tools.jackson.databind.json.JsonMapper;

/** Redpanda injoignable : send() bloque, mais ni l'acheteur ni le tour d'admission ne doivent l'attendre (ADR 0010). */
class PublicationEvenementsTest {

    @Test
    @SuppressWarnings("unchecked")
    void un_envoi_bloque_ne_ralentit_pas_l_appelant() {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), anyString())).thenAnswer(appel -> {
            Thread.sleep(1000); // comme max.block.ms quand Redpanda ne répond pas
            return new CompletableFuture<>();
        });
        PublicationEvenements publication = new PublicationEvenements(kafka, JsonMapper.builder().build(),
                "file-attente.evenements", Clock.systemUTC());
        UUID vente = UUID.randomUUID();

        long debut = System.nanoTime();
        for (int i = 0; i < 3; i++) {
            publication.acheteurAdmis(vente, "compte-" + i, i + 1, Instant.now().plusSeconds(600));
        }
        Duration duree = Duration.ofNanos(System.nanoTime() - debut);

        assertThat(duree).isLessThan(Duration.ofMillis(500)); // et non 3 s
        // Les 3 événements partent quand même, dans l'ordre, sur le fil d'envoi.
        verify(kafka, timeout(10_000).times(3)).send(eq("file-attente.evenements"), eq(vente.toString()), anyString());
    }
}
