package fr.esgi.ticketrush.reservation.infrastructure.evenements;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Le topic de la réservation est créé au démarrage s'il n'existe pas (un seul nœud Redpanda en local, dette D4).
 * Un message du catalogue qui échoue (base indisponible) est réessayé toutes les 2 s sans avancer l'offset :
 * une vente programmée ne doit jamais être perdue, sinon ses places n'existent pas pour la réservation.
 */
@Configuration
class ConfigurationKafka {

    @Bean
    NewTopic topicReservation(@Value("${ticketrush.reservation.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }

    @Bean
    DefaultErrorHandler gestionErreursCatalogue() {
        return new DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
