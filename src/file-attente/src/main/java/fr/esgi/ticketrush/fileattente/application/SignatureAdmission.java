package fr.esgi.ticketrush.fileattente.application;

import java.time.Instant;
import java.util.UUID;

/** Port de signature du jeton d'admission (ADR 0006) : seule la file d'attente détient la clé privée. */
public interface SignatureAdmission {

    String signer(String compte, UUID spectacleId, Instant emisLe, Instant expireLe);
}
