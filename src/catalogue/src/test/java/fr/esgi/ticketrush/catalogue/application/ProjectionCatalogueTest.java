package fr.esgi.ticketrush.catalogue.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.esgi.ticketrush.catalogue.domaine.CategorieDePlaces;
import fr.esgi.ticketrush.catalogue.domaine.Spectacle;

class ProjectionCatalogueTest {

    final List<ResumeSpectacle> enregistres = new ArrayList<>();
    final ProjectionCatalogue projection = new ProjectionCatalogue(new VueEnMemoire());

    @Test
    void resume_les_places_par_categorie_triees_par_nom() {
        Instant maintenant = Instant.parse("2026-11-20T09:00:00Z");
        Spectacle spectacle = Spectacle.programmer(UUID.randomUUID(), "Concert", "Orchestre de Paris", "Accor Arena", "Paris",
                Instant.parse("2026-12-20T19:00:00Z"), Instant.parse("2026-11-24T18:00:00Z"), "EUR",
                List.of(new CategorieDePlaces("fosse", 4500, 3), new CategorieDePlaces("assise", 6500, 2)),
                maintenant, UUID::randomUUID);

        projection.projeter(spectacle.venteProgrammee(maintenant));

        assertThat(enregistres).hasSize(1);
        ResumeSpectacle resume = enregistres.getFirst();
        assertThat(resume.id()).isEqualTo(spectacle.id());
        assertThat(resume.artiste()).isEqualTo("Orchestre de Paris");
        assertThat(resume.salle()).isEqualTo("Accor Arena");
        assertThat(resume.categories()).containsExactly(
                new ResumeSpectacle.Categorie("assise", 6500, 2),
                new ResumeSpectacle.Categorie("fosse", 4500, 3));
    }

    class VueEnMemoire implements VueCatalogue {

        @Override
        public void enregistrer(ResumeSpectacle resume) {
            enregistres.add(resume);
        }

        @Override
        public Optional<ResumeSpectacle> resume(UUID id) {
            return Optional.empty();
        }

        @Override
        public List<ResumeSpectacle> aVenir(Instant maintenant) {
            return List.of();
        }
    }
}
