package fr.esgi.ticketrush.catalogue.infrastructure.cache;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

import fr.esgi.ticketrush.catalogue.application.ResumeSpectacle;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cache de la consultation du catalogue dans Redis (ADR 0011, Q14) : lecture dans le cache, sinon dans PostgreSQL
 * puis mise en cache pour quelques secondes (cache-aside). Une panne de Redis ne bloque pas la lecture : l'erreur
 * est journalisée et la requête lit PostgreSQL.
 */
@Configuration
@EnableCaching
class ConfigurationCache implements CachingConfigurer {

    @Bean
    CacheManager gestionnaireCache(RedisConnectionFactory redis, JsonMapper json,
                                   @Value("${ticketrush.catalogue.duree-cache}") Duration duree) {
        JavaType liste = json.getTypeFactory().constructCollectionType(List.class, ResumeSpectacle.class);
        JavaType un = json.constructType(ResumeSpectacle.class);
        // Écritures immédiates : sinon le vidage de la liste après une programmation est fait plus tard, en tâche
        // de fond, et une lecture juste après peut encore servir l'ancienne liste.
        return RedisCacheManager.builder(RedisCacheWriter.create(redis, ecriture -> ecriture.immediateWrites()))
                .withInitialCacheConfigurations(Map.of(
                        "spectacles-a-venir", configuration(duree, json, liste),
                        "spectacle", configuration(duree, json, un)))
                // Vidage reporté après la validation de la transaction : sinon une lecture faite entre le vidage et la
                // validation remettrait l'ancienne liste en cache pour 5 s.
                .transactionAware()
                .build();
    }

    private static RedisCacheConfiguration configuration(Duration duree, JsonMapper json, JavaType type) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(duree)
                .disableCachingNullValues()
                .prefixCacheNameWith("catalogue:")
                .serializeValuesWith(SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(json, type)));
    }

    /** Redis indisponible : on journalise et on continue sans cache, au lieu de renvoyer une erreur. */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler();
    }
}
