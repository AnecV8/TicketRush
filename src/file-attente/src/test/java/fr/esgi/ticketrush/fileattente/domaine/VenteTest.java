package fr.esgi.ticketrush.fileattente.domaine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class VenteTest {

    static final Instant OUVERTURE = Instant.parse("2026-11-24T18:00:00Z");
    static final Vente VENTE = new Vente(UUID.randomUUID(), OUVERTURE);

    @Test
    void trois_etapes_autour_de_l_ouverture() {
        assertThat(VENTE.etape(OUVERTURE.minus(Duration.ofMinutes(16)))).isEqualTo(Vente.Etape.TROP_TOT);
        assertThat(VENTE.etape(OUVERTURE.minus(Duration.ofMinutes(15)))).isEqualTo(Vente.Etape.SALLE_ATTENTE);
        assertThat(VENTE.etape(OUVERTURE.minusMillis(1))).isEqualTo(Vente.Etape.SALLE_ATTENTE);
        assertThat(VENTE.etape(OUVERTURE)).isEqualTo(Vente.Etape.OUVERTE);
    }

    @Test
    void trop_tot_l_entree_est_refusee() {
        assertThatThrownBy(() -> VENTE.rang(OUVERTURE.minus(Duration.ofHours(1)), 1, 0.5))
                .isInstanceOf(EntreeRefusee.class).hasMessageContaining("15 minutes");
    }

    @Test
    void avant_l_ouverture_le_rang_est_tire_au_sort() {
        assertThat(VENTE.rang(OUVERTURE.minusSeconds(60), 999, 0.42)).isEqualTo(0.42);
    }

    @Test
    void apres_l_ouverture_le_rang_est_l_ordre_d_arrivee() {
        double premier = VENTE.rang(OUVERTURE.plusMillis(100), 1, 0.9);
        double second = VENTE.rang(OUVERTURE.plusMillis(200), 2, 0.1);
        assertThat(premier).isLessThan(second);
    }

    @Test
    void les_tires_au_sort_passent_avant_les_arrivees_apres_l_ouverture() {
        double tireAuSort = VENTE.rang(OUVERTURE.minusSeconds(1), 1, 0.999);
        double premierApresOuverture = VENTE.rang(OUVERTURE, 1, 0.0);
        assertThat(tireAuSort).isLessThan(premierApresOuverture);
    }

    @Test
    void stock_epuise_la_file_est_fermee_et_n_accepte_plus_personne() {
        Vente epuisee = new Vente(UUID.randomUUID(), OUVERTURE, true);
        assertThat(epuisee.etape(OUVERTURE.plusSeconds(60))).isEqualTo(Vente.Etape.FERMEE);
        assertThatThrownBy(() -> epuisee.rang(OUVERTURE.plusSeconds(60), 1, 0.5))
                .isInstanceOf(EntreeRefusee.class).hasMessageContaining("vendues");
    }

    @Test
    void attente_estimee_selon_le_debit() {
        assertThat(Vente.attenteEstimee(1, 50)).isEqualTo(Duration.ofSeconds(1));
        assertThat(Vente.attenteEstimee(50, 50)).isEqualTo(Duration.ofSeconds(1));
        assertThat(Vente.attenteEstimee(51, 50)).isEqualTo(Duration.ofSeconds(2));
        assertThat(Vente.attenteEstimee(50_000, 50)).isEqualTo(Duration.ofSeconds(1_000));
    }
}
