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

    private final VueCatalogue vue;
    private final Clock horloge;

    public ConsulterCatalogue(VueCatalogue vue, Clock horloge) {
        this.vue = vue;
        this.horloge = horloge;
    }

    /** Lu dans le cache s'il y est (5 s au plus), sinon dans le modèle de lecture puis mis en cache (ADR 0011). */
    @Cacheable("spectacles-a-venir")
    public List<ResumeSpectacle> spectaclesAVenir() {
        return vue.aVenir(horloge.instant());
    }

    /** Un spectacle inconnu n'est pas mis en cache : il sera visible dès sa création. */
    @Cacheable(cacheNames = "spectacle", unless = "#result == null")
    public Optional<ResumeSpectacle> spectacle(UUID id) {
        return vue.resume(id);
    }
}
