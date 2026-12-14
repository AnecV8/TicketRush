package fr.esgi.ticketrush.analytique.infrastructure.web;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.esgi.ticketrush.analytique.application.ConsulterTableau;
import fr.esgi.ticketrush.analytique.application.SpectacleSuivi;

/**
 * Les spectacles de l'organisateur connecté (rôle vérifié par la sécurité), pour choisir le tableau de bord à
 * ouvrir. Le compte est celui du jeton (sub) : on ne voit jamais les spectacles d'un autre organisateur.
 */
@RestController
@RequestMapping("/api/analytique/spectacles")
class SpectaclesSuivisControleur {

    private final ConsulterTableau consulter;

    SpectaclesSuivisControleur(ConsulterTableau consulter) {
        this.consulter = consulter;
    }

    @GetMapping
    List<SpectacleSuivi> mesSpectacles(@AuthenticationPrincipal Jwt jeton) {
        return consulter.spectaclesDe(jeton.getSubject());
    }
}
