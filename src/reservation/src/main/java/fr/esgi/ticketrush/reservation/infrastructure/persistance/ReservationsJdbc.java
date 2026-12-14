package fr.esgi.ticketrush.reservation.infrastructure.persistance;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import fr.esgi.ticketrush.reservation.application.ModificationConcurrente;
import fr.esgi.ticketrush.reservation.application.Reservations;
import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;
import fr.esgi.ticketrush.reservation.domaine.Reservation;
import fr.esgi.ticketrush.reservation.domaine.StatutReservation;

/** Réservations dans PostgreSQL, avec un verrou optimiste sur la colonne version. */
@Repository
class ReservationsJdbc implements Reservations {

    private static final String COLONNES = "id, compte, spectacle_id, statut, devise, cle_idempotence, cree_le, expire_le, version";

    private final JdbcTemplate jdbc;

    ReservationsJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void ajouter(Reservation reservation) {
        jdbc.update("""
                INSERT INTO reservation (id, compte, spectacle_id, statut, devise, montant_total_centimes, cree_le, expire_le,
                                         version, cle_idempotence)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, reservation.id(), reservation.compte(), reservation.spectacleId(), reservation.statut().name(),
                reservation.devise(), reservation.montantTotalCentimes(), Timestamp.from(reservation.creeLe()),
                Timestamp.from(reservation.expireLe()), reservation.version(), reservation.cleIdempotence());
        jdbc.batchUpdate("INSERT INTO place_reservee (reservation_id, place_id, categorie, prix_centimes) VALUES (?, ?, ?, ?)",
                reservation.places(), 10, (ps, place) -> {
                    ps.setObject(1, reservation.id());
                    ps.setObject(2, place.placeId());
                    ps.setString(3, place.categorie());
                    ps.setLong(4, place.prixCentimes());
                });
    }

    @Override
    public Optional<Reservation> trouver(UUID id) {
        return jdbc.query("SELECT " + COLONNES + " FROM reservation WHERE id = ?", this::ligne, id).stream().findFirst();
    }

    @Override
    public Optional<Reservation> trouverParCle(String compte, String cleIdempotence) {
        return jdbc.query("SELECT " + COLONNES + " FROM reservation WHERE compte = ? AND cle_idempotence = ?", this::ligne,
                compte, cleIdempotence).stream().findFirst();
    }

    @Override
    public void enregistrer(Reservation reservation) {
        int modifiee = jdbc.update("UPDATE reservation SET statut = ?, version = version + 1 WHERE id = ? AND version = ?",
                reservation.statut().name(), reservation.id(), reservation.version());
        if (modifiee == 0) {
            throw new ModificationConcurrente(reservation.id());
        }
        reservation.versionEnregistree();
    }

    @Override
    public List<UUID> aExaminer(Instant maintenant, int limite) {
        return jdbc.query("""
                SELECT id FROM reservation
                WHERE statut IN ('BLOQUEE', 'PAIEMENT_EN_COURS') AND expire_le <= ?
                ORDER BY expire_le LIMIT ?
                """, (rs, n) -> rs.getObject("id", UUID.class), Timestamp.from(maintenant), limite);
    }

    private Reservation ligne(ResultSet rs, int numero) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        List<PlaceReservee> places = jdbc.query(
                "SELECT place_id, categorie, prix_centimes FROM place_reservee WHERE reservation_id = ? ORDER BY place_id",
                (p, n) -> new PlaceReservee(p.getObject("place_id", UUID.class), p.getString("categorie"), p.getLong("prix_centimes")),
                id);
        return Reservation.reconstituer(id, rs.getString("compte"), rs.getObject("spectacle_id", UUID.class), places,
                rs.getString("devise"), rs.getString("cle_idempotence"), rs.getTimestamp("cree_le").toInstant(),
                rs.getTimestamp("expire_le").toInstant(), StatutReservation.valueOf(rs.getString("statut")), rs.getInt("version"));
    }
}
