package fr.esgi.ticketrush.reservation.infrastructure.securite;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.util.Date;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import fr.esgi.ticketrush.reservation.application.AdmissionRefusee;

/**
 * Deuxième vérification du jeton d'admission, après la passerelle (défense en profondeur, ADR 0006, §3) : c'est la
 * réservation qui protège le stock. Même contrôles que la passerelle (signature ES256 avec la clé publique de la
 * file seule, émetteur, expiration, même compte que le jeton d'accès), plus la vente, que seule la réservation
 * connaît : elle est renvoyée à l'appelant, qui la compare au spectacle demandé. Aucun appel réseau.
 */
@Component
public class VerificationAdmission {

    private static final String EMETTEUR = "file-attente";

    private final ECDSAVerifier verificateur;

    VerificationAdmission(@Value("${ticketrush.reservation.cle-admission-publique}") Resource fichierCle)
            throws IOException, ParseException, JOSEException {
        this.verificateur = new ECDSAVerifier(ECKey.parse(fichierCle.getContentAsString(StandardCharsets.UTF_8)));
    }

    /** @return la vente pour laquelle l'acheteur a été admis (claim « vente ») */
    public UUID venteAdmise(String jeton, String compte) {
        if (jeton == null || jeton.isBlank()) {
            throw new AdmissionRefusee("admission_absente", "Passez par la file d'attente avant de réserver");
        }
        try {
            SignedJWT jwt = SignedJWT.parse(jeton);
            if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(verificateur)) {
                throw new AdmissionRefusee("admission_signature", "Jeton d'admission falsifié");
            }
            JWTClaimsSet contenu = jwt.getJWTClaimsSet();
            if (!EMETTEUR.equals(contenu.getIssuer())) {
                throw new AdmissionRefusee("admission_emetteur", "Jeton d'admission d'un autre émetteur");
            }
            if (contenu.getExpirationTime() == null || contenu.getExpirationTime().before(new Date())) {
                throw new AdmissionRefusee("admission_expiree", "Jeton d'admission expiré");
            }
            if (!compte.equals(contenu.getSubject())) {
                throw new AdmissionRefusee("admission_autre_compte", "Jeton d'admission émis pour un autre compte");
            }
            return UUID.fromString(contenu.getStringClaim("vente"));
        } catch (ParseException | JOSEException | IllegalArgumentException | NullPointerException illisible) {
            throw new AdmissionRefusee("admission_illisible", "Jeton d'admission illisible");
        }
    }
}
