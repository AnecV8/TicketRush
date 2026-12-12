package fr.esgi.ticketrush.analytique.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.esgi.ticketrush.analytique.domaine.Evenement;
import fr.esgi.ticketrush.analytique.domaine.MouvementsFile;
import fr.esgi.ticketrush.analytique.domaine.Ventes;

/**
 * Traite un lot de messages en une seule transaction (ADR 0007, §1) : les identifiants sont notés comme traités,
 * puis seuls les nouveaux sont appliqués aux agrégats. L'offset n'est validé qu'après le retour de cette méthode,
 * donc après la validation de la transaction : un lot relu après une panne ne compte rien deux fois (Q9).
 */
@Service
public class TraiterLot {

    /** Ce qu'a donné le lot, pour les métriques (mesurées après la validation). */
    public record Bilan(List<Evenement.VenteConfirmee> ventesComptees, int dejaTraites, int nonUtilises, int rejetes) {
    }

    private final Projections projections;

    public TraiterLot(Projections projections) {
        this.projections = projections;
    }

    @Transactional
    public Bilan traiter(List<MessageLu> lot) {
        List<Evenement> utiles = new ArrayList<>();
        int nonUtilises = 0;
        int rejetes = 0;
        for (MessageLu message : lot) {
            switch (message) {
                case MessageLu.Utile utile -> utiles.add(utile.evenement());
                case MessageLu.NonUtilise ignore -> nonUtilises++;
                case MessageLu.Rejete rejet -> {
                    projections.rejeter(rejet);
                    rejetes++;
                }
            }
        }

        Set<UUID> nouveaux = projections.marquerTraites(utiles.stream().map(Evenement::id).toList());
        List<Evenement.VenteConfirmee> ventes = new ArrayList<>();
        List<Evenement.MouvementFile> mouvements = new ArrayList<>();
        int dejaTraites = 0;
        for (Evenement evenement : utiles) {
            if (!nouveaux.remove(evenement.id())) {
                dejaTraites++; // déjà compté, ou présent deux fois dans le même lot
                continue;
            }
            switch (evenement) {
                case Evenement.VenteProgrammee programmee -> projections.enregistrerSpectacle(programmee);
                case Evenement.VenteConfirmee confirmee -> ventes.add(confirmee);
                case Evenement.MouvementFile mouvement -> mouvements.add(mouvement);
            }
        }
        Ventes sommes = Ventes.de(ventes);
        if (!sommes.estVide()) {
            projections.ajouterVentes(sommes);
        }
        MouvementsFile file = MouvementsFile.de(mouvements);
        if (!file.estVide()) {
            projections.ajouterMouvementsFile(file);
        }
        return new Bilan(List.copyOf(ventes), dejaTraites, nonUtilises, rejetes);
    }
}
