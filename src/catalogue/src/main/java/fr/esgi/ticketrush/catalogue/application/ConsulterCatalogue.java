package fr.esgi.ticketrush.catalogue.application;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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

    public List<ResumeSpectacle> spectaclesAVenir() {
        return spectacles.aVenir(horloge.instant());
    }

    public Optional<ResumeSpectacle> spectacle(UUID id) {
        return spectacles.resume(id);
    }
}
