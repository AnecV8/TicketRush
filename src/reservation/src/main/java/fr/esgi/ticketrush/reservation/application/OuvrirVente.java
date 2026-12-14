package fr.esgi.ticketrush.reservation.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.esgi.ticketrush.reservation.domaine.PlaceReservee;

/** À la réception de VenteProgrammee (catalogue.evenements, R1), la réservation crée son propre stock de places. */
@Service
public class OuvrirVente {

    private final Stock stock;

    public OuvrirVente(Stock stock) {
        this.stock = stock;
    }

    /** Idempotent : un événement reçu deux fois ne crée pas deux fois les places (section 8). */
    @Transactional
    public boolean executer(UUID spectacleId, String devise, List<PlaceReservee> places) {
        return stock.ouvrirVente(spectacleId, devise, places);
    }
}
