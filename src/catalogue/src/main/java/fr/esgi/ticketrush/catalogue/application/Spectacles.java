package fr.esgi.ticketrush.catalogue.application;

import fr.esgi.ticketrush.catalogue.domaine.Spectacle;

/** Port du modèle d'écriture (CQRS, ADR 0011) : l'agrégat Spectacle et toutes ses places. On n'y lit pas. */
public interface Spectacles {

    void ajouter(Spectacle spectacle);
}
