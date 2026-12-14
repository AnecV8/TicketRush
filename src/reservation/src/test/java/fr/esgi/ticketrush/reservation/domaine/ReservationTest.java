package fr.esgi.ticketrush.reservation.domaine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** La machine à états de la saga (ADR 0014), testée sans base ni Spring. */
class ReservationTest {

    static final Instant MAINTENANT = Instant.parse("2026-12-16T18:00:00Z");
    static final Duration CINQ_MINUTES = Duration.ofMinutes(5);
    static final Duration GRACE = Duration.ofMinutes(2);

    static Reservation reservationDe(int nombrePlaces) {
        List<PlaceReservee> places = java.util.stream.IntStream.range(0, nombrePlaces)
                .mapToObj(i -> new PlaceReservee(UUID.randomUUID(), "fosse", 4500)).toList();
        return Reservation.bloquer(UUID.randomUUID(), "acheteur1", UUID.randomUUID(), places, "EUR", null, MAINTENANT, CINQ_MINUTES);
    }

    @Test
    void une_reservation_bloque_ses_places_pour_cinq_minutes() {
        Reservation reservation = reservationDe(2);
        assertEquals(StatutReservation.BLOQUEE, reservation.statut());
        assertEquals(MAINTENANT.plus(CINQ_MINUTES), reservation.expireLe());
        assertEquals(9000, reservation.montantTotalCentimes());
    }

    @Test
    void refuse_zero_place_plus_de_quatre_places_ou_une_place_en_double() {
        assertThrows(RegleMetierNonRespectee.class, () -> Reservation.verifierDemande(List.of()));
        assertThrows(RegleMetierNonRespectee.class, () -> reservationDe(5));
        UUID place = UUID.randomUUID();
        assertThrows(RegleMetierNonRespectee.class, () -> Reservation.verifierDemande(List.of(place, place)));
    }

    @Test
    void paiement_accepte_confirme_et_produit_vente_confirmee() {
        Reservation reservation = reservationDe(2);
        reservation.commencerPaiement(MAINTENANT.plusSeconds(30));
        VenteConfirmee vente = reservation.confirmer(MAINTENANT.plusSeconds(31));
        assertEquals(StatutReservation.CONFIRMEE, reservation.statut());
        assertEquals(9000, vente.montantTotalCentimes());
        assertEquals(2, vente.places().size());
    }

    @Test
    void on_ne_paie_pas_une_reservation_expiree() {
        Reservation reservation = reservationDe(1);
        assertThrows(RegleMetierNonRespectee.class, () -> reservation.commencerPaiement(MAINTENANT.plus(CINQ_MINUTES)));
        assertEquals(StatutReservation.BLOQUEE, reservation.statut());
    }

    @Test
    void on_ne_paie_pas_deux_fois() {
        Reservation reservation = reservationDe(1);
        reservation.commencerPaiement(MAINTENANT);
        reservation.confirmer(MAINTENANT);
        assertThrows(RegleMetierNonRespectee.class, () -> reservation.commencerPaiement(MAINTENANT));
    }

    @Test
    void prestataire_indisponible_remet_en_attente_de_paiement() {
        Reservation reservation = reservationDe(1);
        reservation.commencerPaiement(MAINTENANT);
        reservation.remettreEnAttente();
        assertEquals(StatutReservation.BLOQUEE, reservation.statut());
    }

    @Test
    void expire_apres_le_delai_mais_jamais_une_reservation_confirmee() {
        Reservation bloquee = reservationDe(1);
        assertFalse(bloquee.expirer(MAINTENANT.plus(CINQ_MINUTES).minusSeconds(1), GRACE));
        assertTrue(bloquee.expirer(MAINTENANT.plus(CINQ_MINUTES), GRACE));
        assertEquals(StatutReservation.EXPIREE, bloquee.statut());

        Reservation confirmee = reservationDe(1);
        confirmee.commencerPaiement(MAINTENANT);
        confirmee.confirmer(MAINTENANT);
        assertFalse(confirmee.expirer(MAINTENANT.plus(Duration.ofHours(1)), GRACE));
    }

    @Test
    void un_paiement_reste_sans_reponse_expire_apres_le_delai_de_grace() {
        Reservation reservation = reservationDe(1);
        reservation.commencerPaiement(MAINTENANT);
        assertFalse(reservation.expirer(MAINTENANT.plus(CINQ_MINUTES), GRACE));
        assertTrue(reservation.expirer(MAINTENANT.plus(CINQ_MINUTES).plus(GRACE), GRACE));
    }
}
