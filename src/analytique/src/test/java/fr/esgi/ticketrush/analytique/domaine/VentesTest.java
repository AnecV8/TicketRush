package fr.esgi.ticketrush.analytique.domaine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.esgi.ticketrush.analytique.domaine.Evenement.PlaceVendue;
import fr.esgi.ticketrush.analytique.domaine.Evenement.VenteConfirmee;
import fr.esgi.ticketrush.analytique.domaine.Ventes.ParCategorie;
import fr.esgi.ticketrush.analytique.domaine.Ventes.ParMinute;
import fr.esgi.ticketrush.analytique.domaine.Ventes.Somme;

class VentesTest {

    static final UUID SPECTACLE = UUID.randomUUID();

    static VenteConfirmee vente(String time, PlaceVendue... places) {
        return new VenteConfirmee(UUID.randomUUID(), Instant.parse(time), SPECTACLE, List.of(places));
    }

    @Test
    void additionne_les_places_et_le_chiffre_d_affaires_par_categorie() {
        Ventes ventes = Ventes.de(List.of(
                vente("2026-11-24T18:00:01Z", new PlaceVendue("fosse", 4500), new PlaceVendue("fosse", 4500)),
                vente("2026-11-24T18:00:02Z", new PlaceVendue("assise", 6500))));

        assertThat(ventes.parCategorie()).containsOnly(
                entry(new ParCategorie(SPECTACLE, "fosse"), new Somme(2, 9000)),
                entry(new ParCategorie(SPECTACLE, "assise"), new Somme(1, 6500)));
    }

    @Test
    void la_minute_est_celle_du_fait_metier() {
        Ventes ventes = Ventes.de(List.of(
                vente("2026-11-24T18:00:59.999Z", new PlaceVendue("fosse", 4500)),
                vente("2026-11-24T18:01:00Z", new PlaceVendue("fosse", 4500))));

        assertThat(ventes.parMinute()).containsOnly(
                entry(new ParMinute(SPECTACLE, Instant.parse("2026-11-24T18:00:00Z")), new Somme(1, 4500)),
                entry(new ParMinute(SPECTACLE, Instant.parse("2026-11-24T18:01:00Z")), new Somme(1, 4500)));
    }

    @Test
    void l_ordre_de_lecture_ne_change_pas_les_sommes() {
        VenteConfirmee a = vente("2026-11-24T18:00:01Z", new PlaceVendue("fosse", 4500));
        VenteConfirmee b = vente("2026-11-24T18:03:00Z", new PlaceVendue("assise", 6500), new PlaceVendue("fosse", 4500));

        assertThat(Ventes.de(List.of(a, b)).parCategorie()).isEqualTo(Ventes.de(List.of(b, a)).parCategorie());
        assertThat(Ventes.de(List.of(a, b)).parMinute()).isEqualTo(Ventes.de(List.of(b, a)).parMinute());
    }

    @Test
    void aucun_evenement_aucune_somme() {
        assertThat(Ventes.de(List.of()).estVide()).isTrue();
    }
}
