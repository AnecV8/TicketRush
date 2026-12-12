package fr.esgi.ticketrush.fileattente.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Port de sortie : les faits de la file publiés pour l'analytique (R6, contrats dans contrats/file-attente/).
 * Envoi direct, sans boîte d'envoi (ADR 0010) : si Redpanda est indisponible, l'événement est perdu mais
 * l'acheteur garde sa place.
 */
public interface EvenementsFile {

    void acheteurEntre(UUID spectacleId, String compte, double rang, boolean salleAttente);

    void entreeEnDouble(UUID spectacleId, String compte);

    void acheteurAdmis(UUID spectacleId, String compte, double rang, Instant admisJusqua);
}
