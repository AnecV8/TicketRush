package fr.esgi.ticketrush.fileattente.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import fr.esgi.ticketrush.fileattente.domaine.Vente;

/**
 * Contrôle d'admission (ADR 0005, ADR 0010) : à chaque tour (une fois par seconde), les N premiers de chaque vente
 * ouverte sont admis et reçoivent un jeton d'admission signé. La réservation ne reçoit donc jamais plus de N
 * nouveaux acheteurs par seconde (Q2).
 */
@Service
public class AdmettreLesSuivants {

    /** Au plus 10 s de verrou si l'instance tombe pendant un tour ; sinon il est rendu dès la fin du tour. */
    private static final Duration TOUR = Duration.ofSeconds(10);

    private final Files files;
    private final EvenementsFile evenements;
    private final SignatureAdmission signature;
    private final Clock horloge;
    private final int debitParSeconde;
    private final Duration validiteJeton;

    public AdmettreLesSuivants(Files files, EvenementsFile evenements, SignatureAdmission signature, Clock horloge,
                               @Value("${ticketrush.file-attente.debit-par-seconde}") int debitParSeconde,
                               @Value("${ticketrush.file-attente.duree-jeton-admission}") Duration validiteJeton) {
        this.files = files;
        this.evenements = evenements;
        this.signature = signature;
        this.horloge = horloge;
        this.debitParSeconde = debitParSeconde;
        this.validiteJeton = validiteJeton;
    }

    /** Renvoie le nombre d'acheteurs admis pendant ce tour, toutes ventes confondues. */
    public int admettre() {
        Instant maintenant = horloge.instant();
        int admis = 0;
        for (UUID spectacleId : files.ventes()) {
            boolean ouverte = files.vente(spectacleId).map(v -> v.etape(maintenant) == Vente.Etape.OUVERTE).orElse(false);
            if (!ouverte || !files.prendreLeTourAdmission(spectacleId, TOUR)) {
                continue;
            }
            // Le jeton est enregistré AVANT de retirer le compte de la file : à aucun moment l'acheteur n'est ni dans
            // la file ni admis. S'il revient entre les deux, l'entrée lui rend son jeton ; si l'instance tombe entre
            // les deux, il reste en tête de file et sera admis au tour suivant.
            // Le verrou est tenu pendant tout le tour : deux tours en même temps liraient les mêmes premiers de la
            // file et les admettraient deux fois (vu au test de charge de Q12, quand un tour a duré plus d'1 s).
            try {
                Instant expiration = maintenant.plus(validiteJeton);
                for (EnTete enTete : files.premiers(spectacleId, debitParSeconde)) {
                    String compte = enTete.compte();
                    files.admettre(spectacleId, compte, signature.signer(compte, spectacleId, maintenant, expiration), validiteJeton);
                    files.retirer(spectacleId, compte);
                    evenements.acheteurAdmis(spectacleId, compte, enTete.rang(), expiration, maintenant);
                    admis++;
                }
            } finally {
                files.rendreLeTourAdmission(spectacleId);
            }
        }
        return admis;
    }
}
