package fr.esgi.ticketrush.analytique.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import fr.esgi.ticketrush.analytique.domaine.Evenement;
import fr.esgi.ticketrush.analytique.domaine.MouvementsFile;
import fr.esgi.ticketrush.analytique.domaine.Ventes;

/** Port de stockage des agrégats, dans le schéma analytique (ADR 0007). Toujours appelé dans une transaction. */
public interface Projections {

    /**
     * Note ces identifiants comme traités et renvoie ceux qui ne l'étaient pas encore (ON CONFLICT DO NOTHING) :
     * seuls ceux-là sont appliqués aux agrégats, ce qui écarte les doublons de la livraison « au moins une fois ».
     */
    Set<UUID> marquerTraites(Collection<UUID> ids);

    /** Copie l'organisateur et le titre du spectacle ; relire l'événement ne change rien. */
    void enregistrerSpectacle(Evenement.VenteProgrammee vente);

    void ajouterVentes(Ventes ventes);

    void ajouterMouvementsFile(MouvementsFile mouvements);

    void rejeter(MessageLu.Rejete rejet);
}
