package fr.esgi.ticketrush.fileattente.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import fr.esgi.ticketrush.fileattente.domaine.Vente;

/** Cas d'utilisation de l'acheteur : entrer dans la file d'une vente, puis consulter sa place (Q4, Q12, Q13). */
@Service
public class EntrerDansLaFile {

    private final Files files;
    private final EvenementsFile evenements;
    private final Clock horloge;
    private final int debitParSeconde;

    public EntrerDansLaFile(Files files, EvenementsFile evenements, Clock horloge,
                            @Value("${ticketrush.file-attente.debit-par-seconde}") int debitParSeconde) {
        this.files = files;
        this.evenements = evenements;
        this.horloge = horloge;
        this.debitParSeconde = debitParSeconde;
    }

    /** Entrer deux fois ne change rien : le compte garde sa première position (Q13). */
    public PlaceDansLaFile entrer(UUID spectacleId, String compte) {
        Vente vente = files.vente(spectacleId).orElseThrow(() -> new VenteInconnue(spectacleId));
        Instant maintenant = horloge.instant();
        Optional<String> jeton = files.jetonAdmission(spectacleId, compte);
        if (jeton.isPresent()) {
            return PlaceDansLaFile.admis(vente.etape(maintenant), jeton.get()); // déjà admis : il ne repasse pas dans la file
        }
        if (vente.stockEpuise()) {
            return place(vente, maintenant, null); // tout est vendu : il n'entre pas dans la file
        }
        if (files.position(spectacleId, compte).isEmpty()) {
            boolean salleAttente = vente.etape(maintenant) != Vente.Etape.OUVERTE;
            long numero = salleAttente ? 0 : files.prochainNumero(spectacleId);
            double rang = vente.rang(maintenant, numero, ThreadLocalRandom.current().nextDouble());
            if (files.ajouterSiAbsent(spectacleId, compte, rang)) {
                evenements.acheteurEntre(spectacleId, compte, rang, salleAttente, maintenant);
            } else {
                evenements.entreeEnDouble(spectacleId, compte, maintenant); // deux demandes simultanées du même compte
            }
        } else {
            evenements.entreeEnDouble(spectacleId, compte, maintenant);
        }
        return place(vente, maintenant, files.position(spectacleId, compte).orElseThrow());
    }

    /** Vide si le compte n'est pas dans la file de cette vente. Tout est vendu : tout le monde reçoit l'étape FERMEE. */
    public Optional<PlaceDansLaFile> consulter(UUID spectacleId, String compte) {
        Vente vente = files.vente(spectacleId).orElseThrow(() -> new VenteInconnue(spectacleId));
        Instant maintenant = horloge.instant();
        Optional<String> jeton = files.jetonAdmission(spectacleId, compte);
        if (jeton.isPresent()) {
            return Optional.of(PlaceDansLaFile.admis(vente.etape(maintenant), jeton.get()));
        }
        if (vente.stockEpuise()) {
            return Optional.of(place(vente, maintenant, null));
        }
        return files.position(spectacleId, compte).map(position -> place(vente, maintenant, position));
    }

    private PlaceDansLaFile place(Vente vente, Instant maintenant, Long position) {
        Vente.Etape etape = vente.etape(maintenant);
        return etape == Vente.Etape.OUVERTE
                ? new PlaceDansLaFile(etape, position, Vente.attenteEstimee(position, debitParSeconde), null)
                : new PlaceDansLaFile(etape, null, null, null);
    }
}
