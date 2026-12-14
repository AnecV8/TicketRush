package fr.esgi.ticketrush.catalogue.infrastructure.persistance;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.catalogue.application.ResumeSpectacle;
import fr.esgi.ticketrush.catalogue.application.VueCatalogue;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptateur PostgreSQL du modèle de lecture (CQRS, ADR 0011) : table spectacle_lecture, une ligne par spectacle,
 * catégories en JSON. Une lecture est une requête simple, sans jointure ni regroupement des places.
 */
@Repository
class VueCatalogueJdbc implements VueCatalogue {

    private static final String COLONNES = "SELECT id, titre, artiste, salle, lieu, debut, ouverture_vente, devise, categories FROM spectacle_lecture";
    private static final TypeReference<List<ResumeSpectacle.Categorie>> CATEGORIES = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    VueCatalogueJdbc(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void enregistrer(ResumeSpectacle resume) {
        jdbc.update("""
                INSERT INTO spectacle_lecture (id, titre, artiste, salle, lieu, debut, ouverture_vente, devise, categories)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                """, resume.id(), resume.titre(), resume.artiste(), resume.salle(), resume.lieu(),
                Timestamp.from(resume.debut()), Timestamp.from(resume.ouvertureVente()), resume.devise(),
                json.writeValueAsString(resume.categories()));
    }

    @Override
    public Optional<ResumeSpectacle> resume(UUID id) {
        return jdbc.query(COLONNES + " WHERE id = ?", this::ligne, id).stream().findFirst();
    }

    @Override
    public List<ResumeSpectacle> aVenir(Instant maintenant) {
        return jdbc.query(COLONNES + " WHERE debut > ? ORDER BY debut, id", this::ligne, Timestamp.from(maintenant));
    }

    private ResumeSpectacle ligne(ResultSet rs, int numero) throws SQLException {
        return new ResumeSpectacle(rs.getObject("id", UUID.class), rs.getString("titre"), rs.getString("artiste"),
                rs.getString("salle"), rs.getString("lieu"), rs.getTimestamp("debut").toInstant(),
                rs.getTimestamp("ouverture_vente").toInstant(), rs.getString("devise"),
                json.readValue(rs.getString("categories"), CATEGORIES));
    }
}
