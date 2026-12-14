package fr.esgi.ticketrush.catalogue.infrastructure.persistance;

import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.catalogue.application.Spectacles;
import fr.esgi.ticketrush.catalogue.domaine.Place;
import fr.esgi.ticketrush.catalogue.domaine.Spectacle;

/**
 * Adaptateur PostgreSQL du modèle d'écriture (CQRS, ADR 0011) : tables spectacle et place.
 * Les places sont insérées par lots (jusqu'à 5 000 par spectacle). Les lectures passent par VueCatalogueJdbc.
 */
@Repository
class SpectaclesJdbc implements Spectacles {

    private final JdbcTemplate jdbc;

    SpectaclesJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void ajouter(Spectacle spectacle) {
        jdbc.update("""
                INSERT INTO spectacle (id, organisateur_id, titre, artiste, salle, lieu, debut, ouverture_vente, devise)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, spectacle.id(), spectacle.organisateurId(), spectacle.titre(), spectacle.artiste(), spectacle.salle(), spectacle.lieu(),
                Timestamp.from(spectacle.debut()), Timestamp.from(spectacle.ouvertureVente()), spectacle.devise());
        List<Place> places = spectacle.places();
        jdbc.batchUpdate("INSERT INTO place (place_id, spectacle_id, libelle, categorie, prix_centimes) VALUES (?, ?, ?, ?, ?)",
                places, 500, (requete, place) -> {
                    requete.setObject(1, place.placeId());
                    requete.setObject(2, spectacle.id());
                    requete.setString(3, place.libelle());
                    requete.setString(4, place.categorie());
                    requete.setLong(5, place.prixCentimes());
                });
    }
}
