package fr.esgi.ticketrush.catalogue.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port du modèle de lecture (CQRS, ADR 0011) : un résumé par spectacle, prêt à afficher, jamais les places une par une.
 * Il n'est écrit que par la projection.
 */
public interface VueCatalogue {

    void enregistrer(ResumeSpectacle resume);

    Optional<ResumeSpectacle> resume(UUID id);

    List<ResumeSpectacle> aVenir(Instant maintenant);
}
