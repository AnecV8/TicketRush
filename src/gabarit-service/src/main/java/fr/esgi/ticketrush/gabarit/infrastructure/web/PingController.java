package fr.esgi.ticketrush.gabarit.infrastructure.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.esgi.ticketrush.gabarit.application.PingService;
import fr.esgi.ticketrush.gabarit.domaine.Pong;

/**
 * Exemple d'adaptateur entrant : traduit HTTP vers le cas d'utilisation.
 */
@RestController
@RequestMapping("/api/gabarit")
class PingController {

    private final PingService pingService;

    PingController(PingService pingService) {
        this.pingService = pingService;
    }

    @GetMapping("/ping")
    Pong ping() {
        return pingService.ping();
    }
}