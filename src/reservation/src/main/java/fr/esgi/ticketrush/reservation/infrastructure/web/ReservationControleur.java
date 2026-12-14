package fr.esgi.ticketrush.reservation.infrastructure.web;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.esgi.ticketrush.reservation.application.ConsulterPlaces;
import fr.esgi.ticketrush.reservation.application.ConsulterReservation;
import fr.esgi.ticketrush.reservation.application.EtatPlace;
import fr.esgi.ticketrush.reservation.application.PayerReservation;
import fr.esgi.ticketrush.reservation.application.ReserverPlaces;
import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;
import fr.esgi.ticketrush.reservation.domaine.Reservation;
import fr.esgi.ticketrush.reservation.domaine.StatutReservation;
import fr.esgi.ticketrush.reservation.infrastructure.securite.VerificationAdmission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Adaptateur HTTP de l'acheteur. Le compte est toujours celui du jeton d'accès (sub) : on ne peut ni réserver
 * ni payer pour un autre. Les deux POST demandent aussi le jeton d'admission (en-tête Jeton-Admission).
 */
@RestController
@RequestMapping("/api/reservations")
class ReservationControleur {

    static final String ENTETE_ADMISSION = "Jeton-Admission";

    private final ReserverPlaces reserver;
    private final PayerReservation payer;
    private final ConsulterReservation consulter;
    private final ConsulterPlaces plan;
    private final VerificationAdmission admission;
    private final Mesures mesures;

    ReservationControleur(ReserverPlaces reserver, PayerReservation payer, ConsulterReservation consulter,
                          ConsulterPlaces plan, VerificationAdmission admission, Mesures mesures) {
        this.reserver = reserver;
        this.payer = payer;
        this.consulter = consulter;
        this.plan = plan;
        this.admission = admission;
        this.mesures = mesures;
    }

    /** Bloque des places : 201 si toutes sont obtenues, 409 si l'une est déjà prise (rien n'est bloqué). */
    @PostMapping
    ResponseEntity<VueReservation> reserver(@Valid @RequestBody DemandeReservation corps, @AuthenticationPrincipal Jwt jeton,
                                            @RequestHeader(value = ENTETE_ADMISSION, required = false) String jetonAdmission,
                                            @RequestHeader(value = "Idempotency-Key", required = false) String cleIdempotence) {
        String compte = jeton.getSubject();
        UUID venteAdmise = admission.venteAdmise(jetonAdmission, compte);
        Reservation reservation = reserver.executer(new ReserverPlaces.Demande(compte, venteAdmise, corps.spectacleId(),
                corps.placeIds(), cleIdempotence));
        mesures.reservationBloquee();
        return ResponseEntity.created(URI.create("/api/reservations/" + reservation.id())).body(VueReservation.de(reservation));
    }

    /** Paie : 200 si confirmée, 402 si le paiement est refusé (places libérées), 503 si le prestataire ne répond pas. */
    @PostMapping("/{id}/paiement")
    ResponseEntity<VueReservation> payer(@PathVariable UUID id, @AuthenticationPrincipal Jwt jeton,
                                         @RequestHeader(value = ENTETE_ADMISSION, required = false) String jetonAdmission) {
        admission.venteAdmise(jetonAdmission, jeton.getSubject());
        Reservation reservation = payer.executer(id, jeton.getSubject());
        mesures.paiement(reservation.statut());
        HttpStatus statut = reservation.statut() == StatutReservation.CONFIRMEE ? HttpStatus.OK : HttpStatus.PAYMENT_REQUIRED;
        return ResponseEntity.status(statut).body(VueReservation.de(reservation));
    }

    @GetMapping("/{id}")
    VueReservation detail(@PathVariable UUID id, @AuthenticationPrincipal Jwt jeton) {
        return VueReservation.de(consulter.executer(id, jeton.getSubject()));
    }

    /** Plan de salle : places libres ou non. Sert à l'acheteur pour choisir, et au test de charge Q1. */
    @GetMapping("/ventes/{spectacleId}/places")
    List<EtatPlace> places(@PathVariable UUID spectacleId) {
        return plan.executer(spectacleId);
    }

    record DemandeReservation(@NotNull UUID spectacleId, @NotEmpty List<@NotNull UUID> placeIds) {
    }

    record VueReservation(UUID id, UUID spectacleId, StatutReservation statut, List<PlaceReservee> places,
                          long montantTotalCentimes, String devise, Instant expireLe) {

        static VueReservation de(Reservation reservation) {
            return new VueReservation(reservation.id(), reservation.spectacleId(), reservation.statut(), reservation.places(),
                    reservation.montantTotalCentimes(), reservation.devise(), reservation.expireLe());
        }
    }
}
