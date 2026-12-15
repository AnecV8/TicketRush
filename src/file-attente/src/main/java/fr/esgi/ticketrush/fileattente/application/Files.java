package fr.esgi.ticketrush.fileattente.application;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import fr.esgi.ticketrush.fileattente.domaine.Vente;

/** Port de stockage des files d'attente, une par vente (adaptateur Redis, ADR 0010). */
public interface Files {

    void enregistrerVente(Vente vente);

    Optional<Vente> vente(UUID spectacleId);

    /** Tout est vendu : la vente est fermée, définitivement. */
    void marquerStockEpuise(UUID spectacleId);

    /** Numéro d'arrivée suivant pour cette vente (1, 2, 3…), unique même avec plusieurs instances. */
    long prochainNumero(UUID spectacleId);

    /** Ajoute le compte avec ce rang, sauf s'il est déjà dans la file : un compte = une position (Q13). Vrai s'il a été ajouté. */
    boolean ajouterSiAbsent(UUID spectacleId, String compte, double rang);

    /** Position du compte (1 = prochain admis), vide s'il n'est pas dans la file. */
    Optional<Long> position(UUID spectacleId, String compte);

    Set<UUID> ventes();

    /**
     * Verrou du tour d'admission d'une vente : un seul tour à la fois, même avec plusieurs instances. La durée ne sert
     * que si l'instance tombe pendant le tour ; sinon le verrou est rendu à la fin du tour.
     */
    boolean prendreLeTourAdmission(UUID spectacleId, Duration duree);

    void rendreLeTourAdmission(UUID spectacleId);

    /** Lit les n premiers de la file avec leur rang, dans l'ordre, sans les retirer (ZRANGE WITHSCORES). */
    List<EnTete> premiers(UUID spectacleId, int n);

    /** Garde le jeton d'admission du compte pendant sa durée de validité. */
    void admettre(UUID spectacleId, String compte, String jetonAdmission, Duration validite);

    /** Retire le compte de la file (ZREM), une fois son jeton d'admission enregistré. */
    void retirer(UUID spectacleId, String compte);

    Optional<String> jetonAdmission(UUID spectacleId, String compte);
}
