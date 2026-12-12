package fr.esgi.ticketrush.fileattente.infrastructure.evenements;

import java.time.Duration;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Crée le topic de la file au démarrage, comme le catalogue : 3 partitions, clé = spectacleId.
 * Rétention de 7 jours, fixée à la création : elle couvre la vente et son analyse (ADR 0007).
 */
@Configuration
class ConfigurationKafka {

    @Bean
    NewTopic topicFileAttente(@Value("${ticketrush.file-attente.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofDays(7).toMillis()))
                .build();
    }
}
