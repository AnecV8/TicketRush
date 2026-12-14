package fr.esgi.ticketrush.catalogue.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.esgi.ticketrush.catalogue.domaine.CategorieDePlaces;
import fr.esgi.ticketrush.catalogue.domaine.Spectacle;
import fr.esgi.ticketrush.catalogue.domaine.VenteProgrammee;

/** Cas d'utilisation de l'organisateur : programmer la vente d'un spectacle. */
@Service
public class ProgrammerSpectacle {

    private final Spectacles spectacles;
    private final ProjectionCatalogue projection;
    private final BoiteEnvoi boiteEnvoi;
    private final Clock horloge;

    public ProgrammerSpectacle(Spectacles spectacles, ProjectionCatalogue projection, BoiteEnvoi boiteEnvoi, Clock horloge) {
        this.spectacles = spectacles;
        this.projection = projection;
        this.boiteEnvoi = boiteEnvoi;
        this.horloge = horloge;
    }

    /**
     * Le spectacle (modèle d'écriture), son résumé (modèle de lecture, CQRS) et son événement sont enregistrés
     * ensemble, ou pas du tout (une seule transaction) : la lecture n'a jamais de retard sur l'écriture.
     * La liste en cache est ensuite vidée, après la validation : le nouveau spectacle apparaît tout de suite (ADR 0011).
     */
    @Transactional
    @CacheEvict(cacheNames = "spectacles-a-venir", allEntries = true)
    public UUID executer(Demande demande) {
        Instant maintenant = horloge.instant();
        Spectacle spectacle = Spectacle.programmer(demande.organisateurId(), demande.titre(), demande.artiste(), demande.salle(), demande.lieu(),
                demande.debut(), demande.ouvertureVente(), demande.devise(), demande.categories(), maintenant,
                UUID::randomUUID);
        spectacles.ajouter(spectacle);
        VenteProgrammee evenement = spectacle.venteProgrammee(maintenant);
        projection.projeter(evenement);
        boiteEnvoi.deposer(evenement);
        return spectacle.id();
    }

    public record Demande(UUID organisateurId, String titre, String artiste, String salle, String lieu, Instant debut, Instant ouvertureVente,
                          String devise, List<CategorieDePlaces> categories) {
    }
}
