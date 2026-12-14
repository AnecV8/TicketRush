package fr.esgi.ticketrush.analytique.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.esgi.ticketrush.analytique.domaine.Tableau;

/** Un organisateur ne voit que ses spectacles ; tous les autres cas donnent la même réponse (ADR 0007, §4). */
class ConsulterTableauTest {

    final UUID spectacle = UUID.randomUUID();
    final UUID organisateur = UUID.randomUUID();
    final ConsulterTableau consulter = new ConsulterTableau(new LectureTableaux() {
        final Map<UUID, UUID> organisateurs = Map.of(spectacle, organisateur);

        @Override
        public Optional<UUID> organisateur(UUID spectacleId) {
            return Optional.ofNullable(organisateurs.get(spectacleId));
        }

        @Override
        public List<SpectacleSuivi> spectaclesDe(UUID organisateurId) {
            return organisateurs.entrySet().stream().filter(e -> e.getValue().equals(organisateurId))
                    .map(e -> new SpectacleSuivi(e.getKey(), "Concert")).toList();
        }

        @Override
        public Tableau tableau(UUID spectacleId) {
            return Tableau.de(spectacleId, "Concert", List.of(), List.of(), List.of());
        }
    });

    @Test
    void l_organisateur_du_spectacle_voit_son_tableau() {
        assertThat(consulter.pourOrganisateur(spectacle, organisateur.toString())).isPresent();
    }

    @Test
    void un_autre_organisateur_ne_voit_rien() {
        assertThat(consulter.pourOrganisateur(spectacle, UUID.randomUUID().toString())).isEmpty();
    }

    @Test
    void un_spectacle_inconnu_ou_pas_encore_lu_ne_donne_rien() {
        assertThat(consulter.pourOrganisateur(UUID.randomUUID(), organisateur.toString())).isEmpty();
    }

    @Test
    void un_compte_qui_n_est_pas_un_uuid_ne_donne_rien() {
        assertThat(consulter.pourOrganisateur(spectacle, "service-account")).isEmpty();
        assertThat(consulter.spectaclesDe("service-account")).isEmpty();
    }

    @Test
    void un_organisateur_ne_liste_que_ses_spectacles() {
        assertThat(consulter.spectaclesDe(organisateur.toString())).containsExactly(new SpectacleSuivi(spectacle, "Concert"));
        assertThat(consulter.spectaclesDe(UUID.randomUUID().toString())).isEmpty();
    }
}
