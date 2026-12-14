package fr.esgi.ticketrush.reservation.infrastructure.planification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.reservation.application.ExpirerReservations;
import fr.esgi.ticketrush.reservation.infrastructure.web.Mesures;

/**
 * Toutes les quelques secondes, remet en vente les places des réservations expirées (ADR 0014, Q3).
 * Plusieurs instances peuvent tourner en même temps : le verrou optimiste empêche d'expirer deux fois.
 */
@Component
class TacheExpiration {

    private static final Logger JOURNAL = LoggerFactory.getLogger(TacheExpiration.class);

    private final ExpirerReservations expirer;
    private final Mesures mesures;

    TacheExpiration(ExpirerReservations expirer, Mesures mesures) {
        this.expirer = expirer;
        this.mesures = mesures;
    }

    @Scheduled(fixedDelayString = "${ticketrush.reservation.intervalle-expiration-ms:5000}")
    void expirer() {
        int expirees = expirer.executer();
        mesures.expirees(expirees);
        if (expirees > 0) {
            JOURNAL.info("{} réservation(s) expirée(s), places remises en vente", expirees);
        }
    }
}
