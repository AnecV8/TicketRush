package fr.esgi.ticketrush.analytique.infrastructure.web;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import fr.esgi.ticketrush.analytique.application.ConsulterTableau;
import fr.esgi.ticketrush.analytique.domaine.Tableau;

/**
 * Chaque seconde, relit une fois le tableau de chaque spectacle suivi et ne l'envoie qu'aux flux pour lesquels
 * il a changé (ADR 0007, §4). Le seul état gardé est le dernier tableau envoyé à chaque flux ouvert : n'importe
 * quelle instance peut servir n'importe quel flux.
 */
@Component
class DiffusionTableaux {

    private static final Logger JOURNAL = LoggerFactory.getLogger(DiffusionTableaux.class);

    private static final class Abonnement {
        final UUID spectacleId;
        Tableau dernierEnvoye;

        Abonnement(UUID spectacleId) {
            this.spectacleId = spectacleId;
        }
    }

    private final ConsulterTableau consulter;
    private final Map<SseEmitter, Abonnement> abonnements = new ConcurrentHashMap<>();

    DiffusionTableaux(ConsulterTableau consulter) {
        this.consulter = consulter;
    }

    /** Ouvre un flux et envoie tout de suite le tableau actuel. */
    void abonner(SseEmitter flux, UUID spectacleId, Tableau actuel) {
        Abonnement abonnement = new Abonnement(spectacleId);
        flux.onCompletion(() -> abonnements.remove(flux));
        flux.onError(erreur -> abonnements.remove(flux));
        // À l'expiration du jeton : le flux est fermé proprement, le frontend le rouvre avec un jeton renouvelé.
        flux.onTimeout(flux::complete);
        abonnements.put(flux, abonnement);
        envoyer(flux, abonnement, actuel);
    }

    int fluxOuverts() {
        return abonnements.size();
    }

    @Scheduled(fixedRate = 1000)
    void diffuser() {
        if (abonnements.isEmpty()) {
            return;
        }
        Map<UUID, Tableau> tableaux = new HashMap<>();
        for (Map.Entry<SseEmitter, Abonnement> entree : List.copyOf(abonnements.entrySet())) {
            Abonnement abonnement = entree.getValue();
            Tableau tableau = tableaux.computeIfAbsent(abonnement.spectacleId, consulter::tableau);
            if (!tableau.equals(abonnement.dernierEnvoye)) {
                envoyer(entree.getKey(), abonnement, tableau);
            }
        }
    }

    private void envoyer(SseEmitter flux, Abonnement abonnement, Tableau tableau) {
        synchronized (abonnement) {
            if (Objects.equals(tableau, abonnement.dernierEnvoye)) {
                return;
            }
            try {
                flux.send(SseEmitter.event().name("tableau").data(tableau));
                abonnement.dernierEnvoye = tableau;
            } catch (IOException | IllegalStateException erreur) {
                // Client parti ou flux déjà fermé : on l'oublie.
                JOURNAL.debug("Flux du spectacle {} fermé : {}", abonnement.spectacleId, erreur.getMessage());
                abonnements.remove(flux);
            }
        }
    }
}
