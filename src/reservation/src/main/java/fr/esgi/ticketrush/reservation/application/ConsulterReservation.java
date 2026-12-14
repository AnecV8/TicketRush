package fr.esgi.ticketrush.reservation.application;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.esgi.ticketrush.reservation.domaine.Reservation;

/** L'acheteur consulte l'une de ses réservations (jamais celle d'un autre compte). */
@Service
public class ConsulterReservation {

    private final Reservations reservations;

    public ConsulterReservation(Reservations reservations) {
        this.reservations = reservations;
    }

    @Transactional(readOnly = true)
    public Reservation executer(UUID id, String compte) {
        return reservations.trouver(id)
                .filter(reservation -> reservation.appartientA(compte))
                .orElseThrow(() -> new Introuvable("Réservation inconnue : " + id));
    }
}
