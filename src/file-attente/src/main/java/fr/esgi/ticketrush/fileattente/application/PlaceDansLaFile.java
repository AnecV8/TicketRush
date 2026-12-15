package fr.esgi.ticketrush.fileattente.application;

import java.time.Duration;

import fr.esgi.ticketrush.fileattente.domaine.Vente;

/**
 * Ce que voit l'acheteur. Avant l'ouverture, la position n'est pas encore connue (tirage au sort à l'ouverture) :
 * position et attente sont alors nulles. Une fois admis, il n'a plus de position mais un jeton d'admission.
 * Quand tout est vendu (étape FERMEE), il n'y a plus ni position ni attente.
 */
public record PlaceDansLaFile(Vente.Etape etape, Long position, Duration attenteEstimee, String jetonAdmission) {

    static PlaceDansLaFile admis(Vente.Etape etape, String jetonAdmission) {
        return new PlaceDansLaFile(etape, null, null, jetonAdmission);
    }
}
