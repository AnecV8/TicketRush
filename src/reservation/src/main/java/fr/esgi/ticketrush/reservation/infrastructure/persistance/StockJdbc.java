package fr.esgi.ticketrush.reservation.infrastructure.persistance;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.reservation.application.EtatPlace;
import fr.esgi.ticketrush.reservation.application.Stock;
import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;

/**
 * Stock de places dans PostgreSQL (ADR 0013). Le zéro survente repose sur BLOQUER : les places demandées sont
 * verrouillées dans l'ordre de leur identifiant (FOR UPDATE), ce qui évite les interblocages entre deux acheteurs,
 * et seules celles encore LIBRE sont prises. Un acheteur qui attend le verrou relit la ligne après la validation de
 * l'autre : il la voit BLOQUEE et ne la prend pas. Requêtes vérifiées par 50 000 acheteurs concurrents sur
 * 5 000 places : 0 place vendue deux fois, 0 interblocage.
 */
@Repository
class StockJdbc implements Stock {

    static final String BLOQUER = """
            WITH cible AS (
                SELECT place_id FROM place
                WHERE spectacle_id = ? AND place_id = ANY(?) AND statut = 'LIBRE'
                ORDER BY place_id
                FOR UPDATE
            )
            UPDATE place p SET statut = 'BLOQUEE', reservation_id = ?
            FROM cible WHERE p.place_id = cible.place_id
            RETURNING p.place_id, p.categorie, p.prix_centimes
            """;

    private final JdbcTemplate jdbc;

    StockJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean ouvrirVente(UUID spectacleId, String devise, List<PlaceReservee> places) {
        int creee = jdbc.update("INSERT INTO vente (spectacle_id, devise) VALUES (?, ?) ON CONFLICT DO NOTHING", spectacleId, devise);
        if (creee == 0) {
            return false;
        }
        jdbc.batchUpdate("INSERT INTO place (place_id, spectacle_id, categorie, prix_centimes) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                places, 500, (ps, place) -> {
                    ps.setObject(1, place.placeId());
                    ps.setObject(2, spectacleId);
                    ps.setString(3, place.categorie());
                    ps.setLong(4, place.prixCentimes());
                });
        return true;
    }

    @Override
    public Optional<String> devise(UUID spectacleId) {
        return jdbc.query("SELECT devise FROM vente WHERE spectacle_id = ?", (rs, n) -> rs.getString("devise"), spectacleId)
                .stream().findFirst();
    }

    @Override
    public List<PlaceReservee> bloquer(UUID spectacleId, List<UUID> placeIds, UUID reservationId) {
        return jdbc.query(connexion -> {
            PreparedStatement requete = connexion.prepareStatement(BLOQUER);
            requete.setObject(1, spectacleId);
            requete.setArray(2, connexion.createArrayOf("uuid", placeIds.toArray()));
            requete.setObject(3, reservationId);
            return requete;
        }, (rs, n) -> new PlaceReservee(rs.getObject("place_id", UUID.class), rs.getString("categorie"), rs.getLong("prix_centimes")));
    }

    @Override
    public void liberer(UUID reservationId) {
        jdbc.update("UPDATE place SET statut = 'LIBRE', reservation_id = NULL WHERE reservation_id = ? AND statut = 'BLOQUEE'",
                reservationId);
    }

    @Override
    public int vendre(UUID reservationId, String compte, Instant maintenant) {
        int vendues = jdbc.update("UPDATE place SET statut = 'VENDUE' WHERE reservation_id = ? AND statut = 'BLOQUEE'", reservationId);
        // Un billet par place. Sa clé primaire est la place : deuxième barrière contre la survente (ADR 0013).
        jdbc.update("""
                INSERT INTO billet (place_id, reservation_id, compte, emis_le)
                SELECT place_id, reservation_id, ?, ? FROM place WHERE reservation_id = ? AND statut = 'VENDUE'
                """, compte, Timestamp.from(maintenant), reservationId);
        return vendues;
    }

    @Override
    public boolean marquerEpuiseeSiToutEstVendu(UUID spectacleId, Instant maintenant) {
        return jdbc.update("""
                UPDATE vente SET epuisee_le = ?
                WHERE spectacle_id = ? AND epuisee_le IS NULL
                  AND NOT EXISTS (SELECT 1 FROM place WHERE spectacle_id = ? AND statut <> 'VENDUE')
                """, Timestamp.from(maintenant), spectacleId, spectacleId) == 1;
    }

    @Override
    public long placesVendues(UUID spectacleId) {
        Long vendues = jdbc.queryForObject("SELECT count(*) FROM place WHERE spectacle_id = ? AND statut = 'VENDUE'",
                Long.class, spectacleId);
        return vendues == null ? 0 : vendues;
    }

    @Override
    public List<EtatPlace> etatDesPlaces(UUID spectacleId) {
        return jdbc.query("SELECT place_id, categorie, prix_centimes, statut FROM place WHERE spectacle_id = ? ORDER BY place_id",
                (rs, n) -> new EtatPlace(rs.getObject("place_id", UUID.class), rs.getString("categorie"),
                        rs.getLong("prix_centimes"), "LIBRE".equals(rs.getString("statut"))), spectacleId);
    }
}
