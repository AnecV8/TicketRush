package fr.esgi.ticketrush.catalogue.infrastructure.persistance;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.catalogue.application.ResumeSpectacle;
import fr.esgi.ticketrush.catalogue.application.Spectacles;
import fr.esgi.ticketrush.catalogue.domaine.Place;
import fr.esgi.ticketrush.catalogue.domaine.Spectacle;

/** Adaptateur PostgreSQL du port Spectacles. Les places sont insérées par lots (jusqu'à 5 000 par spectacle). */
@Repository
class SpectaclesJdbc implements Spectacles {

    private static final String RESUME = """
            SELECT s.id, s.titre, s.artiste, s.salle, s.lieu, s.debut, s.ouverture_vente, s.devise,
                   p.categorie, min(p.prix_centimes) AS prix_centimes, count(*) AS nombre_places
            FROM spectacle s JOIN place p ON p.spectacle_id = s.id
            """;
    private static final String GROUPEMENT = """
             GROUP BY s.id, s.titre, s.artiste, s.salle, s.lieu, s.debut, s.ouverture_vente, s.devise, p.categorie
             ORDER BY s.debut, s.id, p.categorie
            """;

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

    @Override
    public Optional<ResumeSpectacle> resume(UUID id) {
        return regrouper(jdbc.query(RESUME + " WHERE s.id = ?" + GROUPEMENT, SpectaclesJdbc::ligne, id)).stream().findFirst();
    }

    @Override
    public List<ResumeSpectacle> aVenir(Instant maintenant) {
        return regrouper(jdbc.query(RESUME + " WHERE s.debut > ?" + GROUPEMENT, SpectaclesJdbc::ligne, Timestamp.from(maintenant)));
    }

    private record Ligne(ResumeSpectacle spectacle, ResumeSpectacle.Categorie categorie) {
    }

    private static Ligne ligne(ResultSet rs, int numero) throws SQLException {
        ResumeSpectacle spectacle = new ResumeSpectacle(rs.getObject("id", UUID.class), rs.getString("titre"),
                rs.getString("artiste"), rs.getString("salle"), rs.getString("lieu"), rs.getTimestamp("debut").toInstant(), rs.getTimestamp("ouverture_vente").toInstant(),
                rs.getString("devise"), List.of());
        return new Ligne(spectacle, new ResumeSpectacle.Categorie(rs.getString("categorie"), rs.getLong("prix_centimes"),
                rs.getInt("nombre_places")));
    }

    /** Une ligne SQL par catégorie : on regroupe les catégories sous leur spectacle, dans l'ordre de la requête. */
    private static List<ResumeSpectacle> regrouper(List<Ligne> lignes) {
        Map<UUID, ResumeSpectacle> spectacles = new LinkedHashMap<>();
        Map<UUID, List<ResumeSpectacle.Categorie>> categories = new LinkedHashMap<>();
        for (Ligne ligne : lignes) {
            spectacles.putIfAbsent(ligne.spectacle().id(), ligne.spectacle());
            categories.computeIfAbsent(ligne.spectacle().id(), id -> new ArrayList<>()).add(ligne.categorie());
        }
        return spectacles.values().stream()
                .map(s -> new ResumeSpectacle(s.id(), s.titre(), s.artiste(), s.salle(), s.lieu(), s.debut(), s.ouvertureVente(), s.devise(),
                        List.copyOf(categories.get(s.id()))))
                .toList();
    }
}
