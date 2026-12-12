package fr.esgi.ticketrush.fileattente.infrastructure.redis;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.fileattente.application.Files;
import fr.esgi.ticketrush.fileattente.domaine.Vente;

/**
 * Adaptateur Redis du port Files (ADR 0010). Clés par vente :
 * vente:{id} (heure d'ouverture), compteur:{id} (numéros d'arrivée), file:{id} (ensemble trié compte → rang).
 * L'ensemble « ventes » liste les ventes connues, pour l'admission.
 */
@Repository
class FilesRedis implements Files {

    static final String VENTES = "ventes";

    private final StringRedisTemplate redis;

    FilesRedis(StringRedisTemplate redis) {
        this.redis = redis;
    }

    static String cleVente(UUID id) { return "vente:" + id; }
    static String cleCompteur(UUID id) { return "compteur:" + id; }
    static String cleFile(UUID id) { return "file:" + id; }

    @Override
    public void enregistrerVente(Vente vente) {
        redis.opsForValue().set(cleVente(vente.spectacleId()), Long.toString(vente.ouvertureVente().toEpochMilli()));
        redis.opsForSet().add(VENTES, vente.spectacleId().toString());
    }

    @Override
    public Optional<Vente> vente(UUID spectacleId) {
        return Optional.ofNullable(redis.opsForValue().get(cleVente(spectacleId)))
                .map(ouverture -> new Vente(spectacleId, Instant.ofEpochMilli(Long.parseLong(ouverture))));
    }

    @Override
    public long prochainNumero(UUID spectacleId) {
        return redis.opsForValue().increment(cleCompteur(spectacleId));
    }

    @Override
    public void ajouterSiAbsent(UUID spectacleId, String compte, double rang) {
        redis.opsForZSet().addIfAbsent(cleFile(spectacleId), compte, rang); // ZADD NX
    }

    @Override
    public Optional<Long> position(UUID spectacleId, String compte) {
        return Optional.ofNullable(redis.opsForZSet().rank(cleFile(spectacleId), compte)).map(rang -> rang + 1);
    }
}
