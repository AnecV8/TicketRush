package fr.esgi.ticketrush.reservation.domaine;

/**
 * Au moins une des places demandées n'est plus libre : un autre acheteur l'a bloquée ou achetée avant.
 * C'est le cas normal au pic (ADR 0013) : l'acheteur reçoit un 409 et choisit d'autres places.
 */
public class PlacesIndisponibles extends RuntimeException {

    public PlacesIndisponibles(int demandees, int obtenues) {
        super("Places indisponibles : " + (demandees - obtenues) + " sur " + demandees + " déjà prises");
    }
}
