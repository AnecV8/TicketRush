package fr.esgi.ticketrush.catalogue.domaine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SpectacleTest {

    static final Instant MAINTENANT = Instant.parse("2026-11-20T09:00:00Z");
    static final Instant OUVERTURE = Instant.parse("2026-11-24T18:00:00Z");
    static final Instant DEBUT = Instant.parse("2026-12-20T19:00:00Z");
    static final UUID ORGANISATEUR = UUID.randomUUID();

    static Spectacle programmer(Instant debut, Instant ouverture, List<CategorieDePlaces> categories) {
        return Spectacle.programmer(ORGANISATEUR, " Concert de clôture ", " Orchestre de Paris ", "Accor Arena", "Paris", debut, ouverture, "EUR",
                categories, MAINTENANT, UUID::randomUUID);
    }

    @Test
    void cree_les_places_numerotees_par_categorie() {
        Spectacle spectacle = programmer(DEBUT, OUVERTURE,
                List.of(new CategorieDePlaces("fosse", 4500, 3), new CategorieDePlaces("assise", 6500, 2)));

        assertThat(spectacle.titre()).isEqualTo("Concert de clôture");
        assertThat(spectacle.artiste()).isEqualTo("Orchestre de Paris");
        assertThat(spectacle.salle()).isEqualTo("Accor Arena");
        assertThat(spectacle.places()).hasSize(5)
                .extracting(Place::libelle).containsExactly("Fosse 0001", "Fosse 0002", "Fosse 0003", "Assise 0001", "Assise 0002");
        assertThat(spectacle.places()).extracting(Place::placeId).doesNotHaveDuplicates();
    }

    @Test
    void l_evenement_transporte_tout_ce_dont_les_consommateurs_ont_besoin() {
        Spectacle spectacle = programmer(DEBUT, OUVERTURE, List.of(new CategorieDePlaces("fosse", 4500, 2)));

        VenteProgrammee evenement = spectacle.venteProgrammee(MAINTENANT);

        assertThat(evenement.spectacleId()).isEqualTo(spectacle.id());
        assertThat(evenement.organisateurId()).isEqualTo(ORGANISATEUR);
        assertThat(evenement.ouvertureVente()).isEqualTo(OUVERTURE);
        assertThat(evenement.places()).isEqualTo(spectacle.places());
    }

    @Test
    void artiste_et_salle_sont_facultatifs() {
        Spectacle spectacle = Spectacle.programmer(ORGANISATEUR, "Concert", " ", null, "Paris", DEBUT, OUVERTURE, "EUR",
                List.of(new CategorieDePlaces("fosse", 4500, 1)), MAINTENANT, UUID::randomUUID);

        assertThat(spectacle.artiste()).isNull();
        assertThat(spectacle.salle()).isNull();
    }

    @Test
    void accepte_exactement_5000_places() {
        assertThat(programmer(DEBUT, OUVERTURE, List.of(new CategorieDePlaces("fosse", 4500, 5_000))).places()).hasSize(5_000);
    }

    @Test
    void refuse_plus_de_5000_places() {
        assertThatThrownBy(() -> programmer(DEBUT, OUVERTURE,
                List.of(new CategorieDePlaces("fosse", 4500, 4_000), new CategorieDePlaces("assise", 6500, 1_001))))
                .isInstanceOf(RegleMetierNonRespectee.class).hasMessageContaining("5000");
    }

    @Test
    void refuse_une_ouverture_dans_le_passe() {
        assertThatThrownBy(() -> programmer(DEBUT, MAINTENANT.minusSeconds(1), List.of(new CategorieDePlaces("fosse", 4500, 1))))
                .isInstanceOf(RegleMetierNonRespectee.class).hasMessageContaining("futur");
    }

    @Test
    void refuse_un_spectacle_qui_commence_avant_l_ouverture() {
        assertThatThrownBy(() -> programmer(OUVERTURE, DEBUT, List.of(new CategorieDePlaces("fosse", 4500, 1))))
                .isInstanceOf(RegleMetierNonRespectee.class).hasMessageContaining("commencer après");
    }

    @Test
    void refuse_une_categorie_en_double_ou_mal_nommee() {
        assertThatThrownBy(() -> programmer(DEBUT, OUVERTURE,
                List.of(new CategorieDePlaces("fosse", 4500, 1), new CategorieDePlaces("fosse", 3000, 1))))
                .isInstanceOf(RegleMetierNonRespectee.class).hasMessageContaining("double");
        assertThatThrownBy(() -> programmer(DEBUT, OUVERTURE, List.of(new CategorieDePlaces("Fosse VIP", 4500, 1))))
                .isInstanceOf(RegleMetierNonRespectee.class).hasMessageContaining("Nom de catégorie");
    }

    @Test
    void refuse_un_prix_negatif_ou_une_categorie_vide() {
        assertThatThrownBy(() -> programmer(DEBUT, OUVERTURE, List.of(new CategorieDePlaces("fosse", -1, 1))))
                .isInstanceOf(RegleMetierNonRespectee.class);
        assertThatThrownBy(() -> programmer(DEBUT, OUVERTURE, List.of(new CategorieDePlaces("fosse", 4500, 0))))
                .isInstanceOf(RegleMetierNonRespectee.class);
    }
}
