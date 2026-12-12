package fr.esgi.ticketrush.fileattente.application;

import java.util.Optional;
import java.util.UUID;

import fr.esgi.ticketrush.fileattente.domaine.Vente;

/** Port de stockage des files d'attente, une par vente (adaptateur Redis, ADR 0010). */
public interface Files {

    void enregistrerVente(Vente vente);

    Optional<Vente> vente(UUID spectacleId);

    /** Numéro d'arrivée suivant pour cette vente (1, 2, 3…), unique même avec plusieurs instances. */
    long prochainNumero(UUID spectacleId);

    /** Ajoute le compte avec ce rang, sauf s'il est déjà dans la file : un compte = une position (Q13). */
    void ajouterSiAbsent(UUID spectacleId, String compte, double rang);

    /** Position du compte (1 = prochain admis), vide s'il n'est pas dans la file. */
    Optional<Long> position(UUID spectacleId, String compte);
}
