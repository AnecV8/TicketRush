package fr.esgi.ticketrush.fileattente.infrastructure.evenements;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Crée le topic de la file au démarrage, comme le catalogue : 3 partitions, clé = spectacleId. */
@Configuration
class ConfigurationKafka {

    @Bean
    NewTopic topicFileAttente(@Value("${ticketrush.file-attente.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }
}
