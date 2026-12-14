package fr.esgi.ticketrush.analytique.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import fr.esgi.ticketrush.analytique.application.ConsulterTableau;
import fr.esgi.ticketrush.analytique.application.LectureTableaux;
import fr.esgi.ticketrush.analytique.application.SpectacleSuivi;
import fr.esgi.ticketrush.analytique.domaine.Tableau;

/** La diffusion relit les agrégats chaque seconde mais n'envoie un tableau que s'il a changé (ADR 0007, §4). */
class DiffusionTableauxTest {

    static class FluxEnregistre extends SseEmitter {
        final List<Object> envois = new ArrayList<>();
        boolean casse;

        @Override
        public void send(SseEventBuilder evenement) throws IOException {
            if (casse) {
                throw new IOException("client parti");
            }
            envois.add(evenement);
        }
    }

    final UUID spectacle = UUID.randomUUID();
    final Map<UUID, Tableau> base = new HashMap<>();
    final DiffusionTableaux diffusion = new DiffusionTableaux(new ConsulterTableau(new LectureTableaux() {
        @Override
        public Optional<UUID> organisateur(UUID spectacleId) {
            return Optional.empty();
        }

        @Override
        public List<SpectacleSuivi> spectaclesDe(UUID organisateurId) {
            return List.of();
        }

        @Override
        public Tableau tableau(UUID spectacleId) {
            return base.get(spectacleId);
        }
    }));

    Tableau ventes(long places) {
        return Tableau.de(spectacle, "Concert", List.of(new Tableau.Categorie("fosse", places, places * 4500)), List.of(), List.of());
    }

    @Test
    void envoie_le_tableau_a_l_ouverture_puis_seulement_quand_il_change() {
        base.put(spectacle, ventes(2));
        FluxEnregistre flux = new FluxEnregistre();
        diffusion.abonner(flux, spectacle, ventes(2));

        diffusion.diffuser();
        diffusion.diffuser();
        assertThat(flux.envois).hasSize(1);

        base.put(spectacle, ventes(3));
        diffusion.diffuser();
        diffusion.diffuser();
        assertThat(flux.envois).hasSize(2);
    }

    @Test
    void un_client_parti_est_oublie() {
        base.put(spectacle, ventes(2));
        FluxEnregistre flux = new FluxEnregistre();
        diffusion.abonner(flux, spectacle, ventes(2));
        assertThat(diffusion.fluxOuverts()).isEqualTo(1);

        flux.casse = true;
        base.put(spectacle, ventes(5));
        diffusion.diffuser();

        assertThat(diffusion.fluxOuverts()).isZero();
    }

    @Test
    void en_attente_vaut_les_entrees_moins_les_admissions() {
        Tableau.File file = Tableau.File.de(List.of(
                new Tableau.MinuteFile(java.time.Instant.parse("2026-11-24T18:00:00Z"), 120, 7, 50),
                new Tableau.MinuteFile(java.time.Instant.parse("2026-11-24T18:01:00Z"), 30, 1, 60)));
        assertThat(file.entrees()).isEqualTo(150);
        assertThat(file.doublons()).isEqualTo(8);
        assertThat(file.admis()).isEqualTo(110);
        assertThat(file.enAttente()).isEqualTo(40);
    }

    @Test
    void les_totaux_sont_la_somme_des_categories() {
        Tableau tableau = Tableau.de(spectacle, "Concert", List.of(
                new Tableau.Categorie("assise", 1, 6500), new Tableau.Categorie("fosse", 2, 9000)), List.of(), List.of());
        assertThat(tableau.places()).isEqualTo(3);
        assertThat(tableau.montantCentimes()).isEqualTo(15500);
    }
}
