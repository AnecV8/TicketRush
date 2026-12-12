package fr.esgi.ticketrush.fileattente.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Port de sortie : les faits de la file publiés pour l'analytique (R6, contrats dans contrats/file-attente/).
 * Envoi direct, sans boîte d'envoi (ADR 0010) : si Redpanda est indisponible, l'événement est perdu mais
 * l'acheteur garde sa place.
 */
public interface EvenementsFile {

    // moment = heure du fait métier (arrivée de l'acheteur, tour d'admission), et non heure de l'envoi.

    void acheteurEntre(UUID spectacleId, String compte, double rang, boolean salleAttente, Instant moment);

    void entreeEnDouble(UUID spectacleId, String compte, Instant moment);

    void acheteurAdmis(UUID spectacleId, String compte, double rang, Instant admisJusqua, Instant moment);
}
