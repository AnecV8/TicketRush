package fr.esgi.ticketrush.catalogue.infrastructure.evenements;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Le topic du catalogue est créé au démarrage s'il n'existe pas (un seul nœud Redpanda en local, dette D4). */
@Configuration
class ConfigurationKafka {

    @Bean
    NewTopic topicCatalogue(@Value("${ticketrush.catalogue.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }
}
