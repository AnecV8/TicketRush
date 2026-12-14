package fr.esgi.ticketrush.catalogue.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.esgi.ticketrush.catalogue.application.RechercherSpectacles.Criteres;
import fr.esgi.ticketrush.catalogue.domaine.Spectacle;

class RechercherSpectaclesTest {

    static final ResumeSpectacle CONCERT = resume("Concert de clôture", "Orchestre de Paris", "Accor Arena", "Paris",
            "2026-12-20T19:00:00Z");
    static final ResumeSpectacle TOURNEE = resume("Tournée d'hiver", "Les Étoiles", "Zénith", "Lille",
            "2026-12-20T23:30:00Z"); // 21/12 à 0 h 30, heure de Paris
    static final ResumeSpectacle SANS_ARTISTE = resume("Gala", null, null, "Lyon", "2026-12-22T19:00:00Z");

    final RechercherSpectacles recherche = new RechercherSpectacles(new ConsulterCatalogue(new SpectaclesFixes(),
            Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC)));

    static ResumeSpectacle resume(String titre, String artiste, String salle, String lieu, String debut) {
        return new ResumeSpectacle(UUID.randomUUID(), titre, artiste, salle, lieu, Instant.parse(debut),
                Instant.parse("2026-12-10T10:00:00Z"), "EUR", List.of());
    }

    List<ResumeSpectacle> chercher(LocalDate date, String lieu, String artiste) {
        return recherche.rechercher(new Criteres(date, lieu, artiste));
    }

    @Test
    void sans_critere_renvoie_tous_les_spectacles_a_venir() {
        assertThat(chercher(null, null, " ")).containsExactly(CONCERT, TOURNEE, SANS_ARTISTE);
    }

    @Test
    void la_date_est_le_jour_a_l_heure_de_paris() {
        assertThat(chercher(LocalDate.parse("2026-12-20"), null, null)).containsExactly(CONCERT);
        assertThat(chercher(LocalDate.parse("2026-12-21"), null, null)).containsExactly(TOURNEE);
    }

    @Test
    void le_lieu_cherche_dans_la_ville_et_la_salle_sans_accents_ni_majuscules() {
        assertThat(chercher(null, "zenith", null)).containsExactly(TOURNEE);
        assertThat(chercher(null, "PARIS", null)).containsExactly(CONCERT);
    }

    @Test
    void l_artiste_est_cherche_dans_une_partie_du_nom() {
        assertThat(chercher(null, null, "etoiles")).containsExactly(TOURNEE);
        assertThat(chercher(null, null, "orchestre")).containsExactly(CONCERT);
    }

    @Test
    void les_criteres_se_cumulent() {
        assertThat(chercher(LocalDate.parse("2026-12-20"), "lille", null)).isEmpty();
        assertThat(chercher(LocalDate.parse("2026-12-20"), "paris", "orchestre")).containsExactly(CONCERT);
    }

    /** Port de persistance en mémoire : trois spectacles à venir. */
    static class SpectaclesFixes implements Spectacles {

        @Override
        public void ajouter(Spectacle spectacle) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ResumeSpectacle> resume(UUID id) {
            return Optional.empty();
        }

        @Override
        public List<ResumeSpectacle> aVenir(Instant maintenant) {
            return List.of(CONCERT, TOURNEE, SANS_ARTISTE);
        }
    }
}
