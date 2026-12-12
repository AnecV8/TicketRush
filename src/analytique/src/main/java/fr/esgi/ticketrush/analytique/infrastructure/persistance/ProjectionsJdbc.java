package fr.esgi.ticketrush.analytique.infrastructure.persistance;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.analytique.application.MessageLu;
import fr.esgi.ticketrush.analytique.application.Projections;
import fr.esgi.ticketrush.analytique.domaine.Evenement;
import fr.esgi.ticketrush.analytique.domaine.MouvementsFile;
import fr.esgi.ticketrush.analytique.domaine.Ventes;

/** Adaptateur PostgreSQL du port Projections (schéma analytique). Une requête par table et par lot, pas par événement. */
@Repository
class ProjectionsJdbc implements Projections {

    private final JdbcTemplate jdbc;

    ProjectionsJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> marquerTraites(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return new HashSet<>();
        }
        List<UUID> nouveaux = jdbc.query(connexion -> {
            var requete = connexion.prepareStatement(
                    "INSERT INTO evenement_traite (id) SELECT DISTINCT unnest(?) ON CONFLICT DO NOTHING RETURNING id");
            requete.setArray(1, connexion.createArrayOf("uuid", ids.toArray()));
            return requete;
        }, (ligne, numero) -> ligne.getObject(1, UUID.class));
        return new HashSet<>(nouveaux);
    }

    @Override
    public void enregistrerSpectacle(Evenement.VenteProgrammee vente) {
        jdbc.update("""
                INSERT INTO spectacle (id, organisateur_id, titre) VALUES (?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET organisateur_id = excluded.organisateur_id, titre = excluded.titre
                """, vente.spectacleId(), vente.organisateurId(), vente.titre());
    }

    @Override
    public void ajouterVentes(Ventes ventes) {
        jdbc.batchUpdate("""
                INSERT INTO ventes_par_categorie (spectacle_id, categorie, places, montant_centimes) VALUES (?, ?, ?, ?)
                ON CONFLICT (spectacle_id, categorie) DO UPDATE
                SET places = ventes_par_categorie.places + excluded.places,
                    montant_centimes = ventes_par_categorie.montant_centimes + excluded.montant_centimes
                """, ventes.parCategorie().entrySet().stream()
                .map(e -> new Object[] {e.getKey().spectacleId(), e.getKey().categorie(),
                        e.getValue().places(), e.getValue().montantCentimes()})
                .toList());
        jdbc.batchUpdate("""
                INSERT INTO ventes_par_minute (spectacle_id, minute, places, montant_centimes) VALUES (?, ?, ?, ?)
                ON CONFLICT (spectacle_id, minute) DO UPDATE
                SET places = ventes_par_minute.places + excluded.places,
                    montant_centimes = ventes_par_minute.montant_centimes + excluded.montant_centimes
                """, ventes.parMinute().entrySet().stream()
                .map(e -> new Object[] {e.getKey().spectacleId(), Timestamp.from(e.getKey().minute()),
                        e.getValue().places(), e.getValue().montantCentimes()})
                .toList());
    }

    @Override
    public void ajouterMouvementsFile(MouvementsFile mouvements) {
        jdbc.batchUpdate("""
                INSERT INTO file_par_minute (spectacle_id, minute, entrees, doublons, admis) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (spectacle_id, minute) DO UPDATE
                SET entrees = file_par_minute.entrees + excluded.entrees,
                    doublons = file_par_minute.doublons + excluded.doublons,
                    admis = file_par_minute.admis + excluded.admis
                """, mouvements.parMinute().entrySet().stream()
                .map(e -> new Object[] {e.getKey().spectacleId(), Timestamp.from(e.getKey().minute()),
                        e.getValue().entrees(), e.getValue().doublons(), e.getValue().admis()})
                .toList());
    }

    @Override
    public void rejeter(MessageLu.Rejete rejet) {
        jdbc.update("""
                INSERT INTO evenement_rejete (topic, partition, "offset", motif, contenu) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, rejet.topic(), rejet.partition(), rejet.offset(), tronquer(rejet.motif(), 200), rejet.contenu());
    }

    private static String tronquer(String texte, int longueur) {
        return texte.length() <= longueur ? texte : texte.substring(0, longueur);
    }
}
