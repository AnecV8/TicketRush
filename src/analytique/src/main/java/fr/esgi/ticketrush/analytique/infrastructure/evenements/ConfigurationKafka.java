package fr.esgi.ticketrush.analytique.infrastructure.evenements;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Un lot qui échoue (base indisponible) est réessayé indéfiniment, toutes les 2 s, sans avancer l'offset.
 * Le gestionnaire par défaut abandonnerait le lot après 10 essais : des ventes seraient perdues pour les
 * agrégats (Q9). Les messages illisibles, eux, ne font pas échouer le lot : ils sont rangés dans evenement_rejete.
 */
@Configuration
class ConfigurationKafka {

    @Bean
    DefaultErrorHandler gestionErreursLot() {
        return new DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
