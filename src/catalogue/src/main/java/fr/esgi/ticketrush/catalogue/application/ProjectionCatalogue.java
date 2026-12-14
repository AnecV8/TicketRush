package fr.esgi.ticketrush.catalogue.application;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.stereotype.Service;

import fr.esgi.ticketrush.catalogue.domaine.Place;
import fr.esgi.ticketrush.catalogue.domaine.VenteProgrammee;

/**
 * Projection (CQRS, ADR 0011) : transforme l'événement VenteProgrammee en résumé du modèle de lecture.
 * Les places sont regroupées une fois ici, et non à chaque lecture.
 */
@Service
public class ProjectionCatalogue {

    private final VueCatalogue vue;

    public ProjectionCatalogue(VueCatalogue vue) {
        this.vue = vue;
    }

    public void projeter(VenteProgrammee evenement) {
        Map<String, ResumeSpectacle.Categorie> categories = new TreeMap<>(); // triées par nom
        for (Place place : evenement.places()) {
            categories.merge(place.categorie(), new ResumeSpectacle.Categorie(place.categorie(), place.prixCentimes(), 1),
                    (dejaVue, nouvelle) -> new ResumeSpectacle.Categorie(dejaVue.nom(), dejaVue.prixCentimes(),
                            dejaVue.nombrePlaces() + 1));
        }
        vue.enregistrer(new ResumeSpectacle(evenement.spectacleId(), evenement.titre(), evenement.artiste(),
                evenement.salle(), evenement.lieu(), evenement.debut(), evenement.ouvertureVente(), evenement.devise(),
                List.copyOf(categories.values())));
    }
}
