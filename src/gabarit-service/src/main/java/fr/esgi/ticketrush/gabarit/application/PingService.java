package fr.esgi.ticketrush.gabarit.application;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import fr.esgi.ticketrush.gabarit.domaine.Pong;

/**
 * Exemple de cas d'utilisation : orchestre le domaine, ne connaît pas le web ni la base.
 */
@Service
public class PingService {

    private final Clock horloge;
    private final String nomService;

    public PingService(Clock horloge, @Value("${spring.application.name}") String nomService) {
        this.horloge = horloge;
        this.nomService = nomService;
    }

    public Pong ping() {
        return new Pong(nomService, horloge.instant());
    }
}