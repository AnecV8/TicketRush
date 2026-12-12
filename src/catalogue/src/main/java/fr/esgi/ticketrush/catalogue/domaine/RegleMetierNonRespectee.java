package fr.esgi.ticketrush.catalogue.domaine;

/** Une demande contredit une règle du catalogue : elle est refusée sans rien enregistrer. */
public class RegleMetierNonRespectee extends RuntimeException {

    public RegleMetierNonRespectee(String message) {
        super(message);
    }
}
