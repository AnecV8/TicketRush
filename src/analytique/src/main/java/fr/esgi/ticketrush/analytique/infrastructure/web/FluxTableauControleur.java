package fr.esgi.ticketrush.analytique.infrastructure.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import fr.esgi.ticketrush.analytique.application.ConsulterTableau;

/**
 * Tableau de bord d'un spectacle en Server-Sent Events (ADR 0007, §4). Le rôle « organisateur » est vérifié par
 * la sécurité ; ici, le compte du jeton doit être l'organisateur du spectacle, sinon 404 sans dire s'il existe.
 * Le flux se ferme à l'expiration du jeton : une connexion ne survit jamais à son jeton.
 */
@RestController
@RequestMapping("/api/analytique/spectacles")
class FluxTableauControleur {

    private final ConsulterTableau consulter;
    private final DiffusionTableaux diffusion;
    private final Clock horloge;

    FluxTableauControleur(ConsulterTableau consulter, DiffusionTableaux diffusion, Clock horloge) {
        this.consulter = consulter;
        this.diffusion = diffusion;
        this.horloge = horloge;
    }

    @GetMapping(path = "/{id}/flux", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<?> flux(@PathVariable UUID id, @AuthenticationPrincipal Jwt jeton) {
        return consulter.pourOrganisateur(id, jeton.getSubject())
                .<ResponseEntity<?>>map(tableau -> {
                    SseEmitter flux = new SseEmitter(dureeRestante(jeton).toMillis());
                    diffusion.abonner(flux, id, tableau);
                    return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).body(flux);
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Spectacle introuvable")));
    }

    /** Temps de validité restant du jeton (sa date exp est vérifiée par la sécurité, donc dans le futur). */
    private Duration dureeRestante(Jwt jeton) {
        Instant expiration = jeton.getExpiresAt();
        if (expiration == null) {
            return Duration.ofMinutes(5); // jeton sans exp : refusé par Keycloak en pratique, on reste prudent
        }
        Duration restante = Duration.between(horloge.instant(), expiration);
        return restante.isNegative() || restante.isZero() ? Duration.ofMillis(1) : restante;
    }
}
