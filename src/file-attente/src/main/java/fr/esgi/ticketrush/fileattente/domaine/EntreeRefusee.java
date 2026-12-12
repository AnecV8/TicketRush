package fr.esgi.ticketrush.fileattente.domaine;

/** L'acheteur ne peut pas entrer dans la file maintenant (salle d'attente pas encore ouverte). */
public class EntreeRefusee extends RuntimeException {

    public EntreeRefusee(String message) {
        super(message);
    }
}
