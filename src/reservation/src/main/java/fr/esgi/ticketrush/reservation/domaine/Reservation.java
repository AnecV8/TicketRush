package fr.esgi.ticketrush.reservation.domaine;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Agrégat Réservation : les places bloquées par un acheteur et la saga de paiement (ADR 0014).
 * Toutes les transitions passent par cette classe, qui refuse celles que la machine à états n'autorise pas.
 * Elle ne touche pas au stock : c'est le cas d'utilisation qui bloque, libère ou vend les places dans la même transaction.
 */
public final class Reservation {

    /** Nombre maximal de places dans une même réservation (ADR 0006 : règle de la réservation, pas du jeton). */
    public static final int PLACES_MAX = 4;

    private final UUID id;
    private final String compte;
    private final UUID spectacleId;
    private final List<PlaceReservee> places;
    private final String devise;
    private final String cleIdempotence;
    private final Instant creeLe;
    private final Instant expireLe;
    private StatutReservation statut;
    private int version;

    private Reservation(UUID id, String compte, UUID spectacleId, List<PlaceReservee> places, String devise,
                        String cleIdempotence, Instant creeLe, Instant expireLe, StatutReservation statut, int version) {
        this.id = Objects.requireNonNull(id);
        this.compte = Objects.requireNonNull(compte);
        this.spectacleId = Objects.requireNonNull(spectacleId);
        this.places = List.copyOf(places);
        this.devise = Objects.requireNonNull(devise);
        this.cleIdempotence = cleIdempotence;
        this.creeLe = Objects.requireNonNull(creeLe);
        this.expireLe = Objects.requireNonNull(expireLe);
        this.statut = Objects.requireNonNull(statut);
        this.version = version;
    }

    /** Vérifie une demande avant de toucher au stock : 1 à 4 places, sans doublon. */
    public static void verifierDemande(List<UUID> placeIds) {
        if (placeIds == null || placeIds.isEmpty()) {
            throw new RegleMetierNonRespectee("Choisissez au moins une place");
        }
        if (placeIds.size() > PLACES_MAX) {
            throw new RegleMetierNonRespectee("Au plus " + PLACES_MAX + " places par réservation");
        }
        if (new HashSet<>(placeIds).size() != placeIds.size()) {
            throw new RegleMetierNonRespectee("Une même place est demandée deux fois");
        }
    }

    /** Crée la réservation des places que le stock vient de bloquer pour cet acheteur. */
    public static Reservation bloquer(UUID id, String compte, UUID spectacleId, List<PlaceReservee> places, String devise,
                                      String cleIdempotence, Instant maintenant, Duration dureeBlocage) {
        verifierDemande(places.stream().map(PlaceReservee::placeId).toList());
        return new Reservation(id, compte, spectacleId, places, devise, cleIdempotence, maintenant,
                maintenant.plus(dureeBlocage), StatutReservation.BLOQUEE, 0);
    }

    /** Recharge une réservation enregistrée (adaptateur de persistance). */
    public static Reservation reconstituer(UUID id, String compte, UUID spectacleId, List<PlaceReservee> places, String devise,
                                           String cleIdempotence, Instant creeLe, Instant expireLe,
                                           StatutReservation statut, int version) {
        return new Reservation(id, compte, spectacleId, places, devise, cleIdempotence, creeLe, expireLe, statut, version);
    }

    /** Étape 1 de la saga : on va appeler le prestataire. Refusé si la réservation a expiré ou n'attend plus de paiement. */
    public void commencerPaiement(Instant maintenant) {
        exiger(StatutReservation.BLOQUEE, "payer");
        if (!maintenant.isBefore(expireLe)) {
            throw new RegleMetierNonRespectee("La réservation a expiré : les places ont été remises en vente");
        }
        statut = StatutReservation.PAIEMENT_EN_COURS;
    }

    /** Paiement accepté : la réservation est confirmée et le fait VenteConfirmee est produit. */
    public VenteConfirmee confirmer(Instant maintenant) {
        exiger(StatutReservation.PAIEMENT_EN_COURS, "confirmer");
        statut = StatutReservation.CONFIRMEE;
        return new VenteConfirmee(id, spectacleId, places, montantTotalCentimes(), devise, maintenant);
    }

    /** Paiement refusé : compensation, le cas d'utilisation libère les places. */
    public void annuler() {
        exiger(StatutReservation.PAIEMENT_EN_COURS, "annuler");
        statut = StatutReservation.ANNULEE;
    }

    /** Prestataire indisponible : on revient à l'attente de paiement, l'acheteur peut réessayer jusqu'à l'expiration. */
    public void remettreEnAttente() {
        exiger(StatutReservation.PAIEMENT_EN_COURS, "remettre en attente");
        statut = StatutReservation.BLOQUEE;
    }

    /**
     * Expire la réservation si son délai est dépassé. Une réservation restée en PAIEMENT_EN_COURS (service arrêté
     * pendant l'appel au prestataire) expire aussi, après un délai de grâce, pour ne pas bloquer ses places à vie.
     *
     * @return true si la réservation vient d'expirer (le cas d'utilisation libère alors ses places)
     */
    public boolean expirer(Instant maintenant, Duration graceSiPaiementEnCours) {
        boolean depassee = switch (statut) {
            case BLOQUEE -> !maintenant.isBefore(expireLe);
            case PAIEMENT_EN_COURS -> !maintenant.isBefore(expireLe.plus(graceSiPaiementEnCours));
            default -> false;
        };
        if (depassee) {
            statut = StatutReservation.EXPIREE;
        }
        return depassee;
    }

    public boolean appartientA(String unCompte) {
        return compte.equals(unCompte);
    }

    public long montantTotalCentimes() {
        return places.stream().mapToLong(PlaceReservee::prixCentimes).sum();
    }

    /** Appelée par l'adaptateur de persistance après un enregistrement réussi (verrou optimiste). */
    public void versionEnregistree() {
        version++;
    }

    private void exiger(StatutReservation attendu, String action) {
        if (statut != attendu) {
            throw new RegleMetierNonRespectee("Impossible de " + action + " une réservation " + statut);
        }
    }

    public UUID id() {
        return id;
    }

    public String compte() {
        return compte;
    }

    public UUID spectacleId() {
        return spectacleId;
    }

    public List<PlaceReservee> places() {
        return places;
    }

    public String devise() {
        return devise;
    }

    public String cleIdempotence() {
        return cleIdempotence;
    }

    public Instant creeLe() {
        return creeLe;
    }

    public Instant expireLe() {
        return expireLe;
    }

    public StatutReservation statut() {
        return statut;
    }

    public int version() {
        return version;
    }
}
