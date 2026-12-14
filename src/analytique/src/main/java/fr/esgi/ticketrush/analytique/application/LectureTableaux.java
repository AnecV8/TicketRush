package fr.esgi.ticketrush.analytique.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import fr.esgi.ticketrush.analytique.domaine.Tableau;

/** Port de lecture des agrégats pour le tableau de bord (schéma analytique). */
public interface LectureTableaux {

    /** L'organisateur du spectacle, d'après la copie de VenteProgrammee ; vide si elle n'est pas encore lue. */
    Optional<UUID> organisateur(UUID spectacleId);

    /** Les spectacles de cet organisateur, par titre. */
    List<SpectacleSuivi> spectaclesDe(UUID organisateurId);

    /** Le tableau d'un spectacle connu : vide de ventes tant qu'aucune n'est comptée. */
    Tableau tableau(UUID spectacleId);
}
