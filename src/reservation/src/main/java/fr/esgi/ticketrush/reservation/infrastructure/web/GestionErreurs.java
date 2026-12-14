package fr.esgi.ticketrush.reservation.infrastructure.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import fr.esgi.ticketrush.reservation.application.AdmissionRefusee;
import fr.esgi.ticketrush.reservation.application.Introuvable;
import fr.esgi.ticketrush.reservation.application.ModificationConcurrente;
import fr.esgi.ticketrush.reservation.application.PaiementIndisponible;
import fr.esgi.ticketrush.reservation.domaine.PlacesIndisponibles;
import fr.esgi.ticketrush.reservation.domaine.RegleMetierNonRespectee;

/** Traduit les refus métier en réponses HTTP au format Problem Details (RFC 9457), comme le catalogue. */
@RestControllerAdvice
class GestionErreurs {

    private static final Logger JOURNAL = LoggerFactory.getLogger(GestionErreurs.class);

    private final Mesures mesures;

    GestionErreurs(Mesures mesures) {
        this.mesures = mesures;
    }

    /** Cas normal au pic : un autre acheteur a été plus rapide. */
    @ExceptionHandler(PlacesIndisponibles.class)
    ProblemDetail placesIndisponibles(PlacesIndisponibles erreur) {
        mesures.reservationRefusee("place_prise");
        return probleme(HttpStatus.CONFLICT, "Places indisponibles", erreur.getMessage());
    }

    @ExceptionHandler(AdmissionRefusee.class)
    ProblemDetail admissionRefusee(AdmissionRefusee erreur) {
        mesures.reservationRefusee(erreur.motif());
        JOURNAL.warn("Réservation refusée : motif={}", erreur.motif()); // jamais le jeton lui-même
        return probleme(HttpStatus.FORBIDDEN, "Jeton d'admission invalide", erreur.getMessage());
    }

    @ExceptionHandler(Introuvable.class)
    ProblemDetail introuvable(Introuvable erreur) {
        return probleme(HttpStatus.NOT_FOUND, "Introuvable", erreur.getMessage());
    }

    @ExceptionHandler(RegleMetierNonRespectee.class)
    ProblemDetail regleNonRespectee(RegleMetierNonRespectee erreur) {
        return probleme(HttpStatus.CONFLICT, "Demande refusée par la réservation", erreur.getMessage());
    }

    /** Paiement et expiration au même moment, ou même clé d'idempotence envoyée deux fois en même temps. */
    @ExceptionHandler({ModificationConcurrente.class, DuplicateKeyException.class})
    ProblemDetail concurrence(RuntimeException erreur) {
        return probleme(HttpStatus.CONFLICT, "Modification concurrente", "Réessayez dans un instant");
    }

    @ExceptionHandler(PaiementIndisponible.class)
    ProblemDetail paiementIndisponible(PaiementIndisponible erreur) {
        return probleme(HttpStatus.SERVICE_UNAVAILABLE, "Paiement indisponible", erreur.getMessage());
    }

    private static ProblemDetail probleme(HttpStatus statut, String titre, String detail) {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(statut, detail);
        probleme.setTitle(titre);
        return probleme;
    }
}
