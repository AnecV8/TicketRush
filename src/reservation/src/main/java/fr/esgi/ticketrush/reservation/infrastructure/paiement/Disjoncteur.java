package fr.esgi.ticketrush.reservation.infrastructure.paiement;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Disjoncteur (circuit breaker, cours partie 9), volontairement simple pour être lu en une minute :
 * <ul>
 *   <li>FERMÉ : les appels passent ; on compte les échecs consécutifs ;</li>
 *   <li>OUVERT après {@code seuil} échecs : on refuse tout de suite, sans appeler le prestataire, pendant {@code pause} ;</li>
 *   <li>SEMI-OUVERT ensuite : un appel d'essai passe ; s'il réussit on referme, sinon on rouvre.</li>
 * </ul>
 * Sans lui, quand le prestataire est en panne (Q3), chaque acheteur attendrait le délai maximal et les threads
 * s'empileraient. Avec lui, la réponse « paiement indisponible » est immédiate.
 */
class Disjoncteur {

    enum Etat { FERME, OUVERT, SEMI_OUVERT }

    private final int seuil;
    private final Duration pause;
    private final Clock horloge;
    private Etat etat = Etat.FERME;
    private int echecsConsecutifs;
    private Instant ouvertLe;

    Disjoncteur(int seuil, Duration pause, Clock horloge) {
        this.seuil = seuil;
        this.pause = pause;
        this.horloge = horloge;
    }

    /** @return true si l'appel peut partir */
    synchronized boolean autoriser() {
        if (etat == Etat.OUVERT && horloge.instant().isAfter(ouvertLe.plus(pause))) {
            etat = Etat.SEMI_OUVERT; // on laisse passer un appel d'essai
            return true;
        }
        return etat == Etat.FERME;
    }

    synchronized void succes() {
        echecsConsecutifs = 0;
        etat = Etat.FERME;
    }

    synchronized void echec() {
        echecsConsecutifs++;
        if (etat == Etat.SEMI_OUVERT || echecsConsecutifs >= seuil) {
            etat = Etat.OUVERT;
            ouvertLe = horloge.instant();
        }
    }

    synchronized Etat etat() {
        return etat;
    }
}
