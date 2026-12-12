package fr.esgi.ticketrush.fileattente.infrastructure.planification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.fileattente.application.AdmettreLesSuivants;

/** Lance un tour d'admission chaque seconde. Désactivable (tests) avec ticketrush.file-attente.admission-automatique=false. */
@Component
@ConditionalOnProperty(name = "ticketrush.file-attente.admission-automatique", havingValue = "true", matchIfMissing = true)
class TacheAdmission {

    private static final Logger JOURNAL = LoggerFactory.getLogger(TacheAdmission.class);

    private final AdmettreLesSuivants admission;

    TacheAdmission(AdmettreLesSuivants admission) {
        this.admission = admission;
    }

    @Scheduled(fixedRate = 1000)
    void tour() {
        int admis = admission.admettre();
        if (admis > 0) {
            JOURNAL.info("{} acheteur(s) admis", admis);
        }
    }
}
