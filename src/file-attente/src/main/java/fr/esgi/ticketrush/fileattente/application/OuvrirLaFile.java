package fr.esgi.ticketrush.fileattente.application;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;

import fr.esgi.ticketrush.fileattente.domaine.Vente;

/** Une vente est programmée au catalogue : sa file d'attente existe désormais (R2). Rejouer l'événement ne change rien. */
@Service
public class OuvrirLaFile {

    private final Files files;

    public OuvrirLaFile(Files files) {
        this.files = files;
    }

    public void venteProgrammee(UUID spectacleId, Instant ouvertureVente) {
        files.enregistrerVente(new Vente(spectacleId, ouvertureVente));
    }
}
