package fr.esgi.ticketrush.reservation.infrastructure.paiement;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import fr.esgi.ticketrush.reservation.application.PrestatairePaiement;
import fr.esgi.ticketrush.reservation.domaine.ResultatPaiement;

/**
 * Couche anticorruption vers le prestataire de paiement simulé (carte de contexte R8) : son vocabulaire
 * (ACCEPTE, REFUSE, codes HTTP) est traduit en ResultatPaiement, et rien de son modèle n'entre dans le domaine.
 * Résilience (ADR 0014, Q3) : délai de connexion et de réponse courts, disjoncteur, clé d'idempotence = réservation.
 * Pas de nouvelle tentative automatique ici : l'acheteur réessaie lui-même, et la clé d'idempotence garantit qu'un
 * second essai ne débite pas deux fois.
 */
@Component
class PrestatairePaiementHttp implements PrestatairePaiement {

    private static final Logger JOURNAL = LoggerFactory.getLogger(PrestatairePaiementHttp.class);

    private final RestClient client;
    private final Disjoncteur disjoncteur;

    PrestatairePaiementHttp(@Value("${ticketrush.paiement.url}") String url,
                            @Value("${ticketrush.paiement.delai-connexion}") Duration delaiConnexion,
                            @Value("${ticketrush.paiement.delai-reponse}") Duration delaiReponse,
                            @Value("${ticketrush.paiement.disjoncteur.seuil}") int seuil,
                            @Value("${ticketrush.paiement.disjoncteur.pause}") Duration pause,
                            Clock horloge) {
        JdkClientHttpRequestFactory fabrique = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(delaiConnexion).build());
        fabrique.setReadTimeout(delaiReponse);
        this.client = RestClient.builder().baseUrl(url).requestFactory(fabrique).build();
        this.disjoncteur = new Disjoncteur(seuil, pause, horloge);
    }

    @Override
    public ResultatPaiement debiter(UUID reservationId, long montantCentimes, String devise) {
        if (!disjoncteur.autoriser()) {
            return new ResultatPaiement.Indisponible("disjoncteur ouvert");
        }
        try {
            ReponsePrestataire reponse = client.post().uri("/paiements")
                    .header("Idempotency-Key", reservationId.toString())
                    .body(Map.of("reference", reservationId.toString(), "montantCentimes", montantCentimes, "devise", devise))
                    .retrieve()
                    .body(ReponsePrestataire.class);
            disjoncteur.succes();
            if (reponse != null && "ACCEPTE".equals(reponse.statut())) {
                return new ResultatPaiement.Accepte(reponse.transactionId());
            }
            return new ResultatPaiement.Refuse(reponse == null ? "réponse vide" : reponse.motif());
        } catch (RestClientException panne) {
            // Délai dépassé, connexion refusée ou erreur 5xx : on ne sait pas, on ne conclut rien.
            disjoncteur.echec();
            JOURNAL.warn("Prestataire de paiement indisponible ({}), disjoncteur {}", panne.getClass().getSimpleName(), disjoncteur.etat());
            return new ResultatPaiement.Indisponible(panne.getClass().getSimpleName());
        }
    }

    record ReponsePrestataire(String statut, String transactionId, String motif) {
    }
}
