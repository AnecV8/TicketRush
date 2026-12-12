package fr.esgi.ticketrush.analytique.application;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import fr.esgi.ticketrush.analytique.domaine.Tableau;

/**
 * Un organisateur ne voit que ses propres spectacles (ADR 0007, §4). Un spectacle d'un autre organisateur,
 * inconnu, ou dont la VenteProgrammee n'est pas encore lue donne la même réponse : rien.
 */
@Service
public class ConsulterTableau {

    private final LectureTableaux lecture;

    public ConsulterTableau(LectureTableaux lecture) {
        this.lecture = lecture;
    }

    public boolean estOrganisateur(UUID spectacleId, String compte) {
        return lecture.organisateur(spectacleId).map(UUID::toString).filter(compte::equals).isPresent();
    }

    public Optional<Tableau> pourOrganisateur(UUID spectacleId, String compte) {
        return estOrganisateur(spectacleId, compte) ? Optional.of(lecture.tableau(spectacleId)) : Optional.empty();
    }

    /** Pour la diffusion, une fois le droit vérifié à l'ouverture du flux. */
    public Tableau tableau(UUID spectacleId) {
        return lecture.tableau(spectacleId);
    }
}
