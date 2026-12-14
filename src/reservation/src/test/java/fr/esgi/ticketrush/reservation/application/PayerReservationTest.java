package fr.esgi.ticketrush.reservation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;
import fr.esgi.ticketrush.reservation.domaine.Reservation;
import fr.esgi.ticketrush.reservation.domaine.ResultatPaiement;
import fr.esgi.ticketrush.reservation.domaine.StatutReservation;
import fr.esgi.ticketrush.reservation.domaine.StockEpuise;
import fr.esgi.ticketrush.reservation.domaine.VenteConfirmee;

/** La saga de paiement (ADR 0014) avec des adaptateurs en mémoire : chaque réponse du prestataire et ses effets. */
class PayerReservationTest {

    static final Instant MAINTENANT = Instant.parse("2026-12-16T18:00:00Z");
    final Clock horloge = Clock.fixed(MAINTENANT, ZoneOffset.UTC);

    final ReservationsEnMemoire reservations = new ReservationsEnMemoire();
    final StockEnMemoire stock = new StockEnMemoire();
    final List<Object> publies = new ArrayList<>();
    final BoiteEnvoi boiteEnvoi = new BoiteEnvoi() {
        public void deposer(VenteConfirmee evenement) { publies.add(evenement); }
        public void deposer(StockEpuise evenement) { publies.add(evenement); }
    };
    /** Sans base : chaque « transaction » appelle directement le code. */
    final TransactionTemplate sansTransaction = new TransactionTemplate() {
        @Override
        public <T> T execute(TransactionCallback<T> action) {
            return action.doInTransaction(null);
        }
    };

    int debits;

    PayerReservation saga(ResultatPaiement reponse) {
        PrestatairePaiement prestataire = (reservation, montant, devise) -> {
            debits++;
            return reponse;
        };
        return new PayerReservation(reservations, stock, boiteEnvoi, prestataire, sansTransaction, horloge);
    }

    Reservation reservationBloquee() {
        Reservation reservation = Reservation.bloquer(UUID.randomUUID(), "acheteur1", stock.spectacle,
                List.of(new PlaceReservee(UUID.randomUUID(), "fosse", 4500)), "EUR", null, MAINTENANT, Duration.ofMinutes(5));
        reservations.ajouter(reservation);
        stock.bloquees.put(reservation.id(), 1);
        return reservation;
    }

    @Test
    void paiement_accepte_vend_les_places_et_publie_vente_confirmee() {
        Reservation reservation = reservationBloquee();
        Reservation finale = saga(new ResultatPaiement.Accepte("tx-1")).executer(reservation.id(), "acheteur1");
        assertEquals(StatutReservation.CONFIRMEE, finale.statut());
        assertEquals(1, stock.vendues);
        assertTrue(publies.get(0) instanceof VenteConfirmee);
    }

    @Test
    void paiement_refuse_libere_les_places_compensation() {
        Reservation reservation = reservationBloquee();
        Reservation finale = saga(new ResultatPaiement.Refuse("carte refusée")).executer(reservation.id(), "acheteur1");
        assertEquals(StatutReservation.ANNULEE, finale.statut());
        assertTrue(stock.liberees.contains(reservation.id()));
        assertTrue(publies.isEmpty());
    }

    @Test
    void prestataire_indisponible_garde_les_places_bloquees_et_previent_l_acheteur() {
        Reservation reservation = reservationBloquee();
        assertThrows(PaiementIndisponible.class,
                () -> saga(new ResultatPaiement.Indisponible("délai dépassé")).executer(reservation.id(), "acheteur1"));
        assertEquals(StatutReservation.BLOQUEE, reservations.trouver(reservation.id()).orElseThrow().statut());
        assertTrue(stock.liberees.isEmpty());
    }

    @Test
    void un_paiement_rejoue_ne_debite_pas_deux_fois() {
        Reservation reservation = reservationBloquee();
        PayerReservation saga = saga(new ResultatPaiement.Accepte("tx-1"));
        saga.executer(reservation.id(), "acheteur1");
        Reservation encore = saga.executer(reservation.id(), "acheteur1");
        assertEquals(StatutReservation.CONFIRMEE, encore.statut());
        assertEquals(1, debits);
    }

    @Test
    void personne_ne_paie_la_reservation_d_un_autre() {
        Reservation reservation = reservationBloquee();
        assertThrows(Introuvable.class, () -> saga(new ResultatPaiement.Accepte("tx")).executer(reservation.id(), "acheteur2"));
    }

    @Test
    void la_derniere_place_vendue_publie_stock_epuise() {
        stock.toutVendu = true;
        Reservation reservation = reservationBloquee();
        saga(new ResultatPaiement.Accepte("tx-1")).executer(reservation.id(), "acheteur1");
        assertTrue(publies.get(1) instanceof StockEpuise);
    }

    @Test
    void l_expiration_libere_les_places_mais_pas_celles_d_une_reservation_payee() {
        Reservation expiree = reservationBloquee();
        Reservation payee = reservationBloquee();
        saga(new ResultatPaiement.Accepte("tx")).executer(payee.id(), "acheteur1");
        ExpirerReservations expirer = new ExpirerReservations(reservations, stock, sansTransaction,
                Clock.fixed(MAINTENANT.plus(Duration.ofMinutes(10)), ZoneOffset.UTC), Duration.ofMinutes(2));
        assertEquals(1, expirer.executer());
        assertEquals(StatutReservation.EXPIREE, reservations.trouver(expiree.id()).orElseThrow().statut());
        assertEquals(StatutReservation.CONFIRMEE, reservations.trouver(payee.id()).orElseThrow().statut());
        assertTrue(stock.liberees.contains(expiree.id()));
    }

    static class ReservationsEnMemoire implements Reservations {
        final Map<UUID, Reservation> parId = new HashMap<>();
        final Map<UUID, Integer> versions = new HashMap<>();

        public void ajouter(Reservation reservation) {
            parId.put(reservation.id(), reservation);
            versions.put(reservation.id(), reservation.version());
        }

        public Optional<Reservation> trouver(UUID id) {
            return Optional.ofNullable(parId.get(id));
        }

        public Optional<Reservation> trouverParCle(String compte, String cle) {
            return Optional.empty();
        }

        public void enregistrer(Reservation reservation) {
            if (versions.get(reservation.id()) != reservation.version()) {
                throw new ModificationConcurrente(reservation.id());
            }
            reservation.versionEnregistree();
            versions.put(reservation.id(), reservation.version());
        }

        public List<UUID> aExaminer(Instant maintenant, int limite) {
            return parId.values().stream()
                    .filter(r -> !r.statut().estFinal() && !r.expireLe().isAfter(maintenant)).map(Reservation::id).toList();
        }
    }

    static class StockEnMemoire implements Stock {
        final UUID spectacle = UUID.randomUUID();
        final Map<UUID, Integer> bloquees = new HashMap<>();
        final List<UUID> liberees = new ArrayList<>();
        int vendues;
        boolean toutVendu;

        public boolean ouvrirVente(UUID spectacleId, String devise, List<PlaceReservee> places) { return true; }
        public Optional<String> devise(UUID spectacleId) { return Optional.of("EUR"); }
        public List<PlaceReservee> bloquer(UUID spectacleId, List<UUID> placeIds, UUID reservationId) { return List.of(); }
        public void liberer(UUID reservationId) { liberees.add(reservationId); bloquees.remove(reservationId); }
        public int vendre(UUID reservationId, String compte, Instant maintenant) {
            int n = bloquees.getOrDefault(reservationId, 0);
            vendues += n;
            return n;
        }
        public boolean marquerEpuiseeSiToutEstVendu(UUID spectacleId, Instant maintenant) { return toutVendu; }
        public long placesVendues(UUID spectacleId) { return vendues; }
        public List<EtatPlace> etatDesPlaces(UUID spectacleId) { return List.of(); }
    }
}
