package fr.esgi.ticketrush.fileattente.infrastructure.redis;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.fileattente.application.EnTete;
import fr.esgi.ticketrush.fileattente.application.Files;
import fr.esgi.ticketrush.fileattente.domaine.Vente;

/**
 * Adaptateur Redis du port Files (ADR 0010). Clés par vente :
 * vente:{id} (heure d'ouverture), compteur:{id} (numéros d'arrivée), file:{id} (ensemble trié compte → rang),
 * admis:{id}:{compte} (jeton d'admission, expire avec lui), tour:{id} (verrou d'admission).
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
    static String cleAdmis(UUID id, String compte) { return "admis:" + id + ":" + compte; }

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
    public boolean ajouterSiAbsent(UUID spectacleId, String compte, double rang) {
        return Boolean.TRUE.equals(redis.opsForZSet().addIfAbsent(cleFile(spectacleId), compte, rang)); // ZADD NX
    }

    @Override
    public Optional<Long> position(UUID spectacleId, String compte) {
        return Optional.ofNullable(redis.opsForZSet().rank(cleFile(spectacleId), compte)).map(rang -> rang + 1);
    }

    @Override
    public Set<UUID> ventes() {
        Set<String> ids = redis.opsForSet().members(VENTES);
        return ids == null ? Set.of() : ids.stream().map(UUID::fromString).collect(Collectors.toSet());
    }

    @Override
    public boolean prendreLeTourAdmission(UUID spectacleId, Duration duree) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("tour:" + spectacleId, "1", duree)); // SET NX PX
    }

    @Override
    public void rendreLeTourAdmission(UUID spectacleId) {
        redis.delete("tour:" + spectacleId);
    }

    @Override
    public List<EnTete> premiers(UUID spectacleId, int n) {
        var premiers = redis.opsForZSet().rangeWithScores(cleFile(spectacleId), 0, n - 1);
        return premiers == null ? List.of() : premiers.stream().map(t -> new EnTete(t.getValue(), t.getScore())).toList();
    }

    @Override
    public void retirer(UUID spectacleId, String compte) {
        redis.opsForZSet().remove(cleFile(spectacleId), compte);
    }

    @Override
    public void admettre(UUID spectacleId, String compte, String jetonAdmission, Duration validite) {
        redis.opsForValue().set(cleAdmis(spectacleId, compte), jetonAdmission, validite);
    }

    @Override
    public Optional<String> jetonAdmission(UUID spectacleId, String compte) {
        return Optional.ofNullable(redis.opsForValue().get(cleAdmis(spectacleId, compte)));
    }
}
