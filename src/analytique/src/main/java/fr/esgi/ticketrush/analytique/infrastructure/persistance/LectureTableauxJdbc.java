package fr.esgi.ticketrush.analytique.infrastructure.persistance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.analytique.application.LectureTableaux;
import fr.esgi.ticketrush.analytique.application.SpectacleSuivi;
import fr.esgi.ticketrush.analytique.domaine.Tableau;

/** Lecture des agrégats du schéma analytique, pour le tableau de bord. */
@Repository
class LectureTableauxJdbc implements LectureTableaux {

    private final JdbcTemplate jdbc;

    LectureTableauxJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> organisateur(UUID spectacleId) {
        return jdbc.query("SELECT organisateur_id FROM spectacle WHERE id = ?",
                (ligne, numero) -> ligne.getObject(1, UUID.class), spectacleId).stream().findFirst();
    }

    @Override
    public List<SpectacleSuivi> spectaclesDe(UUID organisateurId) {
        return jdbc.query("SELECT id, titre FROM spectacle WHERE organisateur_id = ? ORDER BY titre, id",
                (ligne, numero) -> new SpectacleSuivi(ligne.getObject(1, UUID.class), ligne.getString(2)), organisateurId);
    }

    @Override
    public Tableau tableau(UUID spectacleId) {
        String titre = jdbc.query("SELECT titre FROM spectacle WHERE id = ?",
                (ligne, numero) -> ligne.getString(1), spectacleId).stream().findFirst().orElse("");
        List<Tableau.Categorie> parCategorie = jdbc.query("""
                SELECT categorie, places, montant_centimes FROM ventes_par_categorie
                WHERE spectacle_id = ? ORDER BY categorie
                """, (ligne, numero) -> new Tableau.Categorie(ligne.getString(1), ligne.getLong(2), ligne.getLong(3)),
                spectacleId);
        List<Tableau.Minute> parMinute = jdbc.query("""
                SELECT minute, places, montant_centimes FROM ventes_par_minute
                WHERE spectacle_id = ? ORDER BY minute
                """, (ligne, numero) -> new Tableau.Minute(ligne.getTimestamp(1).toInstant(), ligne.getLong(2), ligne.getLong(3)),
                spectacleId);
        List<Tableau.MinuteFile> file = jdbc.query("""
                SELECT minute, entrees, doublons, admis FROM file_par_minute
                WHERE spectacle_id = ? ORDER BY minute
                """, (ligne, numero) -> new Tableau.MinuteFile(ligne.getTimestamp(1).toInstant(), ligne.getLong(2),
                ligne.getLong(3), ligne.getLong(4)), spectacleId);
        return Tableau.de(spectacleId, titre, parCategorie, parMinute, file);
    }
}
