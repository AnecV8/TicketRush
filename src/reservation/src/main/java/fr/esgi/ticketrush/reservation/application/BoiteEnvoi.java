package fr.esgi.ticketrush.reservation.application;

import fr.esgi.ticketrush.reservation.domaine.StockEpuise;
import fr.esgi.ticketrush.reservation.domaine.VenteConfirmee;

/**
 * Port de la boîte d'envoi (outbox, même modèle que l'ADR 0009) : l'événement est écrit dans la même transaction que
 * la vente, puis publié sur reservation.evenements par un relais. Aucune vente confirmée ne peut être perdue.
 */
public interface BoiteEnvoi {

    void deposer(VenteConfirmee evenement);

    void deposer(StockEpuise evenement);
}
