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

/** Cas d'utilisation de l'organisateur : programmer la vente d'un spectacle. */
@Service
public class ProgrammerSpectacle {

    private final Spectacles spectacles;
    private final BoiteEnvoi boiteEnvoi;
    private final Clock horloge;

    public ProgrammerSpectacle(Spectacles spectacles, BoiteEnvoi boiteEnvoi, Clock horloge) {
        this.spectacles = spectacles;
        this.boiteEnvoi = boiteEnvoi;
        this.horloge = horloge;
    }

    /**
     * Le spectacle et son événement sont enregistrés ensemble, ou pas du tout (une seule transaction).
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
        boiteEnvoi.deposer(spectacle.venteProgrammee(maintenant));
        return spectacle.id();
    }

    public record Demande(UUID organisateurId, String titre, String artiste, String salle, String lieu, Instant debut, Instant ouvertureVente,
                          String devise, List<CategorieDePlaces> categories) {
    }
}
