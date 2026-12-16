package fr.esgi.ticketrush.fileattente.application;

import java.util.UUID;

import org.springframework.stereotype.Service;

/** La réservation a vendu la dernière place : la file de cette vente se ferme (R4). Rejouer l'événement ne change rien. */
@Service
public class FermerLaFile {

    private final Files files;

    public FermerLaFile(Files files) {
        this.files = files;
    }

    public void stockEpuise(UUID spectacleId) {
        files.marquerStockEpuise(spectacleId);
    }
}
