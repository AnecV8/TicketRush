package fr.esgi.ticketrush.reservation.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import fr.esgi.ticketrush.reservation.domaine.Reservation;

/**
 * Remet en vente les places des réservations expirées (ADR 0014). Lancé toutes les quelques secondes.
 * Chaque réservation est traitée dans sa propre transaction ; si elle a été payée entre-temps, le verrou optimiste
 * fait échouer l'expiration et on passe à la suivante : une réservation payée n'est jamais expirée.
 */
@Service
public class ExpirerReservations {

    private final Reservations reservations;
    private final Stock stock;
    private final TransactionTemplate transaction;
    private final Clock horloge;
    private final Duration grace;

    public ExpirerReservations(Reservations reservations, Stock stock, TransactionTemplate transaction, Clock horloge,
                               @Value("${ticketrush.reservation.grace-paiement}") Duration grace) {
        this.reservations = reservations;
        this.stock = stock;
        this.transaction = transaction;
        this.horloge = horloge;
        this.grace = grace;
    }

    /** @return le nombre de réservations expirées pendant ce passage */
    public int executer() {
        Instant maintenant = horloge.instant();
        int expirees = 0;
        for (UUID id : reservations.aExaminer(maintenant, 200)) {
            try {
                Boolean faite = transaction.execute(statut -> {
                    Reservation reservation = reservations.trouver(id).orElse(null);
                    if (reservation == null || !reservation.expirer(maintenant, grace)) {
                        return false;
                    }
                    reservations.enregistrer(reservation); // échoue si un paiement est passé entre-temps
                    stock.liberer(id);
                    return true;
                });
                if (Boolean.TRUE.equals(faite)) {
                    expirees++;
                }
            } catch (ModificationConcurrente concurrence) {
                // Le paiement a été traité au même moment : c'est lui qui décide du sort des places.
            }
        }
        return expirees;
    }
}
