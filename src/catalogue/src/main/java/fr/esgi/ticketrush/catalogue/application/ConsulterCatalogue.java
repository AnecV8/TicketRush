package fr.esgi.ticketrush.catalogue.application;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cas d'utilisation public : consulter les spectacles à venir (Q14). */
@Service
@Transactional(readOnly = true)
public class ConsulterCatalogue {

    private final Spectacles spectacles;
    private final Clock horloge;

    public ConsulterCatalogue(Spectacles spectacles, Clock horloge) {
        this.spectacles = spectacles;
        this.horloge = horloge;
    }

    /** Lu dans le cache s'il y est (5 s au plus), sinon dans PostgreSQL puis mis en cache (ADR 0011). */
    @Cacheable("spectacles-a-venir")
    public List<ResumeSpectacle> spectaclesAVenir() {
        return spectacles.aVenir(horloge.instant());
    }

    /** Un spectacle inconnu n'est pas mis en cache : il sera visible dès sa création. */
    @Cacheable(cacheNames = "spectacle", unless = "#result == null")
    public Optional<ResumeSpectacle> spectacle(UUID id) {
        return spectacles.resume(id);
    }
}
