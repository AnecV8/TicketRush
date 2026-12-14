package fr.esgi.ticketrush.reservation.infrastructure.web;

import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.reservation.domaine.StatutReservation;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongCounter;

/**
 * Métriques métier de la réservation (section 8 : préfixe ticketrush., aucun identifiant en attribut).
 * La latence HTTP (Q2) est mesurée sans code par l'agent OpenTelemetry.
 */
@Component
public class Mesures {

    private static final AttributeKey<String> RESULTAT = AttributeKey.stringKey("resultat");

    private final LongCounter reservations = GlobalOpenTelemetry.getMeter("ticketrush.reservation")
            .counterBuilder("ticketrush.reservations")
            .setDescription("Demandes de réservation et paiements, par résultat")
            .build();

    void reservationBloquee() {
        reservations.add(1, Attributes.of(RESULTAT, "bloquee"));
    }

    void reservationRefusee(String motif) {
        reservations.add(1, Attributes.of(RESULTAT, "refusee_" + motif));
    }

    void paiement(StatutReservation statut) {
        reservations.add(1, Attributes.of(RESULTAT, statut.name().toLowerCase()));
    }

    public void expirees(int nombre) {
        if (nombre > 0) {
            reservations.add(nombre, Attributes.of(RESULTAT, "expiree"));
        }
    }
}
