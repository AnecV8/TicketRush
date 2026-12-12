package fr.esgi.ticketrush.catalogue.infrastructure.evenements;

import java.util.List;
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

/**
 * Relais de la boîte d'envoi (ADR 0009) : publie sur Redpanda les événements pas encore publiés, dans l'ordre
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
                     @Value("${ticketrush.catalogue.topic}") String topic) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.topic = topic;
    }

    private record AEnvoyer(UUID id, String cle, String contenu) {
    }

    @Scheduled(fixedDelayString = "${ticketrush.boite-envoi.intervalle-ms:500}")
    @Transactional
    public void publier() throws Exception {
        List<AEnvoyer> lot = jdbc.query("""
                SELECT id, cle, contenu FROM boite_envoi
                WHERE publie_le IS NULL ORDER BY cree_le LIMIT 20
                FOR UPDATE SKIP LOCKED
                """, (rs, n) -> new AEnvoyer(rs.getObject("id", UUID.class), rs.getString("cle"), rs.getString("contenu")));
        for (AEnvoyer evenement : lot) {
            // Envoi synchrone : on ne marque publié que ce que Redpanda a confirmé (acks=all).
            kafka.send(topic, evenement.cle(), evenement.contenu()).get(10, TimeUnit.SECONDS);
            jdbc.update("UPDATE boite_envoi SET publie_le = now() WHERE id = ?", evenement.id());
        }
        if (!lot.isEmpty()) {
            JOURNAL.info("{} événement(s) publié(s) sur {}", lot.size(), topic);
        }
    }
}
