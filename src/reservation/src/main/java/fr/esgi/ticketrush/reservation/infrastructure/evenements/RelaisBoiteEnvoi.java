package fr.esgi.ticketrush.reservation.infrastructure.evenements;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;

/**
 * Relais de la boîte d'envoi (même modèle que le catalogue, ADR 0009) : publie sur Redpanda les événements pas encore publiés, dans l'ordre
 * d'écriture, puis les marque publiés. Livraison « au moins une fois » : si le service tombe entre l'envoi et le
 * marquage, l'événement repart au tour suivant, et les consommateurs l'écartent grâce à son id (section 8).
 * FOR UPDATE SKIP LOCKED permet de lancer plusieurs instances sans publier deux fois en parallèle.
 */
@Component
class RelaisBoiteEnvoi {

    private static final Logger JOURNAL = LoggerFactory.getLogger(RelaisBoiteEnvoi.class);

    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;

    RelaisBoiteEnvoi(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka,
                     @Value("${ticketrush.reservation.topic}") String topic) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.topic = topic;
    }

    private record AEnvoyer(UUID id, String cle, String contenu, String traceparent) {
    }

    private static final TextMapGetter<Map<String, String>> LECTEUR = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(Map<String, String> entetes) {
            return entetes.keySet();
        }

        @Override
        public String get(Map<String, String> entetes, String cle) {
            return entetes == null ? null : entetes.get(cle);
        }
    };

    // Lots de 200 : avec 20, le relais publiait 22 à 30 ventes par seconde pour plus de 40 confirmées au pic,
    // et le tableau de bord prenait jusqu'à 17 s de retard. Avec 200 : p95 de 1,5 s (Q6, mesure du 16/12).
    @Scheduled(fixedDelayString = "${ticketrush.boite-envoi.intervalle-ms:500}")
    @Transactional
    public void publier() throws Exception {
        List<AEnvoyer> lot = jdbc.query("""
                SELECT id, cle, contenu, traceparent FROM boite_envoi
                WHERE publie_le IS NULL ORDER BY cree_le LIMIT 200
                FOR UPDATE SKIP LOCKED
                """, (rs, n) -> new AEnvoyer(rs.getObject("id", UUID.class), rs.getString("cle"), rs.getString("contenu"),
                        rs.getString("traceparent")));
        for (AEnvoyer evenement : lot) {
            // L'envoi se fait dans le contexte de trace de la requête d'origine : l'agent OpenTelemetry en tire
            // l'en-tête traceparent du message, et la trace « payer une réservation » continue chez les consommateurs (Q8).
            Map<String, String> entetes = evenement.traceparent() == null ? Map.of() : Map.of("traceparent", evenement.traceparent());
            try (Scope portee = W3CTraceContextPropagator.getInstance().extract(Context.root(), entetes, LECTEUR).makeCurrent()) {
                // Envoi synchrone : on ne marque publié que ce que Redpanda a confirmé (acks=all).
                kafka.send(topic, evenement.cle(), evenement.contenu()).get(10, TimeUnit.SECONDS);
            }
            jdbc.update("UPDATE boite_envoi SET publie_le = now() WHERE id = ?", evenement.id());
        }
        if (!lot.isEmpty()) {
            JOURNAL.info("{} événement(s) publié(s) sur {}", lot.size(), topic);
        }
    }
}
