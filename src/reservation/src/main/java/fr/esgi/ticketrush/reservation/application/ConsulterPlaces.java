package fr.esgi.ticketrush.reservation.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan de salle d'une vente : quelles places sont encore libres (lecture seule, sans verrou). */
@Service
public class ConsulterPlaces {

    private final Stock stock;

    public ConsulterPlaces(Stock stock) {
        this.stock = stock;
    }

    @Transactional(readOnly = true)
    public List<EtatPlace> executer(UUID spectacleId) {
        List<EtatPlace> places = stock.etatDesPlaces(spectacleId);
        if (places.isEmpty()) {
            throw new Introuvable("Vente inconnue : " + spectacleId);
        }
        return places;
    }
}
