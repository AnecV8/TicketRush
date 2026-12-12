package fr.esgi.ticketrush.catalogue.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import fr.esgi.ticketrush.catalogue.domaine.Spectacle;

/** Port de persistance des spectacles. La lecture renvoie des résumés : jamais les 5 000 places d'une vente. */
public interface Spectacles {

    void ajouter(Spectacle spectacle);

    Optional<ResumeSpectacle> resume(UUID id);

    List<ResumeSpectacle> aVenir(Instant maintenant);
}
