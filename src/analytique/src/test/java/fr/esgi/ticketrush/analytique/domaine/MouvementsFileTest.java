package fr.esgi.ticketrush.analytique.domaine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.esgi.ticketrush.analytique.domaine.MouvementsFile.Compteurs;
import fr.esgi.ticketrush.analytique.domaine.MouvementsFile.ParMinute;

class MouvementsFileTest {

    static final UUID SPECTACLE = UUID.randomUUID();

    @Test
    void compte_entrees_doublons_et_admissions_par_minute_du_fait_metier() {
        MouvementsFile file = MouvementsFile.de(List.of(
                new Evenement.AcheteurEntre(UUID.randomUUID(), Instant.parse("2026-11-24T18:00:01Z"), SPECTACLE),
                new Evenement.AcheteurEntre(UUID.randomUUID(), Instant.parse("2026-11-24T18:00:59.999Z"), SPECTACLE),
                new Evenement.EntreeEnDouble(UUID.randomUUID(), Instant.parse("2026-11-24T18:00:30Z"), SPECTACLE),
                new Evenement.AcheteurAdmis(UUID.randomUUID(), Instant.parse("2026-11-24T18:01:00Z"), SPECTACLE)));

        assertThat(file.parMinute()).containsOnly(
                entry(new ParMinute(SPECTACLE, Instant.parse("2026-11-24T18:00:00Z")), new Compteurs(2, 1, 0)),
                entry(new ParMinute(SPECTACLE, Instant.parse("2026-11-24T18:01:00Z")), new Compteurs(0, 0, 1)));
    }

    @Test
    void aucun_mouvement_aucune_somme() {
        assertThat(MouvementsFile.de(List.of()).estVide()).isTrue();
    }
}
