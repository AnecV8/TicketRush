package fr.esgi.ticketrush.catalogue.application;

import fr.esgi.ticketrush.catalogue.domaine.VenteProgrammee;

/**
 * Port de la boîte d'envoi (outbox, ADR 0009) : l'événement est déposé dans la même transaction que le spectacle,
 * puis publié sur Redpanda par un relais. Aucun événement n'est perdu si Redpanda est indisponible.
 */
public interface BoiteEnvoi {

    void deposer(VenteProgrammee evenement);
}
