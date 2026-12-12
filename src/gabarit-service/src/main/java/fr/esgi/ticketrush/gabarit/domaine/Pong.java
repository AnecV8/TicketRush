package fr.esgi.ticketrush.gabarit.domaine;

import java.time.Instant;
import java.util.Objects;

/**
 * Exemple d'objet du domaine : du Java pur, sans Spring ni infrastructure.
 */
public record Pong(String service, Instant heure) {

    public Pong {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(heure, "heure");
    }
}