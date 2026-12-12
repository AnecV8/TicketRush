package fr.esgi.ticketrush.analytique.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import fr.esgi.ticketrush.analytique.domaine.Evenement;
import fr.esgi.ticketrush.analytique.domaine.Evenement.PlaceVendue;
import fr.esgi.ticketrush.analytique.domaine.MouvementsFile;
import fr.esgi.ticketrush.analytique.domaine.Ventes;

/** Règles du traitement d'un lot, sans base ni Kafka : un faux port Projections en mémoire. */
class TraiterLotTest {

    static class ProjectionsEnMemoire implements Projections {
        final Set<UUID> traites = new HashSet<>();
        final List<Evenement.VenteProgrammee> spectacles = new ArrayList<>();
        final List<Ventes> ventes = new ArrayList<>();
        final List<MouvementsFile> file = new ArrayList<>();
        final List<MessageLu.Rejete> rejets = new ArrayList<>();

        @Override
        public Set<UUID> marquerTraites(Collection<UUID> ids) {
            Set<UUID> nouveaux = new HashSet<>();
            for (UUID id : ids) {
                if (traites.add(id)) {
                    nouveaux.add(id);
                }
            }
            return nouveaux;
        }

        @Override
        public void enregistrerSpectacle(Evenement.VenteProgrammee vente) {
            spectacles.add(vente);
        }

        @Override
        public void ajouterVentes(Ventes lot) {
            ventes.add(lot);
        }

        @Override
        public void ajouterMouvementsFile(MouvementsFile mouvements) {
            file.add(mouvements);
        }

        @Override
        public void rejeter(MessageLu.Rejete rejet) {
            rejets.add(rejet);
        }
    }

    final ProjectionsEnMemoire projections = new ProjectionsEnMemoire();
    final TraiterLot traiter = new TraiterLot(projections);
    final UUID spectacle = UUID.randomUUID();

    MessageLu.Utile vente(UUID id) {
        return new MessageLu.Utile(new Evenement.VenteConfirmee(id, Instant.parse("2026-11-24T18:00:01Z"), spectacle,
                List.of(new PlaceVendue("fosse", 4500))));
    }

    @Test
    void un_evenement_deja_traite_n_est_pas_compte_une_seconde_fois() {
        UUID id = UUID.randomUUID();
        TraiterLot.Bilan premier = traiter.traiter(List.of(vente(id)));
        TraiterLot.Bilan rejeu = traiter.traiter(List.of(vente(id)));

        assertThat(premier.ventesComptees()).hasSize(1);
        assertThat(rejeu.ventesComptees()).isEmpty();
        assertThat(rejeu.dejaTraites()).isEqualTo(1);
        assertThat(projections.ventes).hasSize(1);
    }

    @Test
    void un_doublon_dans_le_meme_lot_n_est_compte_qu_une_fois() {
        UUID id = UUID.randomUUID();
        TraiterLot.Bilan bilan = traiter.traiter(List.of(vente(id), vente(id)));

        assertThat(bilan.ventesComptees()).hasSize(1);
        assertThat(bilan.dejaTraites()).isEqualTo(1);
    }

    @Test
    void les_types_inconnus_sont_ignores_et_les_messages_illisibles_ranges() {
        MessageLu.Rejete illisible = new MessageLu.Rejete("reservation.evenements", 0, 42, "JSON invalide", "{oups");
        TraiterLot.Bilan bilan = traiter.traiter(List.of(new MessageLu.NonUtilise("PlaceReservee"), illisible, vente(UUID.randomUUID())));

        assertThat(bilan.nonUtilises()).isEqualTo(1);
        assertThat(bilan.rejetes()).isEqualTo(1);
        assertThat(projections.rejets).containsExactly(illisible);
        assertThat(bilan.ventesComptees()).hasSize(1);
    }

    @Test
    void les_mouvements_de_la_file_sont_comptes_une_seule_fois() {
        Instant t = Instant.parse("2026-11-24T18:00:03Z");
        UUID entree = UUID.randomUUID();
        List<MessageLu> lot = List.of(
                new MessageLu.Utile(new Evenement.AcheteurEntre(entree, t, spectacle)),
                new MessageLu.Utile(new Evenement.AcheteurEntre(entree, t, spectacle)), // doublon de livraison
                new MessageLu.Utile(new Evenement.EntreeEnDouble(UUID.randomUUID(), t, spectacle)),
                new MessageLu.Utile(new Evenement.AcheteurAdmis(UUID.randomUUID(), t, spectacle)));
        TraiterLot.Bilan bilan = traiter.traiter(lot);

        assertThat(bilan.dejaTraites()).isEqualTo(1);
        assertThat(projections.file).hasSize(1);
        assertThat(projections.file.get(0).parMinute().values())
                .containsExactly(new MouvementsFile.Compteurs(1, 1, 1));
        assertThat(projections.ventes).isEmpty();
    }

    @Test
    void une_vente_programmee_alimente_la_copie_des_spectacles() {
        Evenement.VenteProgrammee programmee = new Evenement.VenteProgrammee(UUID.randomUUID(),
                Instant.parse("2026-11-20T09:30:00Z"), spectacle, UUID.randomUUID(), "Concert");
        traiter.traiter(List.of(new MessageLu.Utile(programmee)));

        assertThat(projections.spectacles).containsExactly(programmee);
        assertThat(projections.ventes).isEmpty();
    }
}
