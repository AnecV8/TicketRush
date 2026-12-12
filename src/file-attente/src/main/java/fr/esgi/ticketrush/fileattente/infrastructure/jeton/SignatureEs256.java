package fr.esgi.ticketrush.fileattente.infrastructure.jeton;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import fr.esgi.ticketrush.fileattente.application.SignatureAdmission;

/**
 * Signe le jeton d'admission en ES256 avec la clé privée de la file (ADR 0006). La passerelle et la réservation
 * le vérifient avec la clé publique seule. Contenu : compte (sub), vente, émission, expiration, identifiant unique (jti).
 */
@Component
class SignatureEs256 implements SignatureAdmission {

    static final String EMETTEUR = "file-attente";

    private final ECKey cle;
    private final ECDSASigner signataire;

    SignatureEs256(@Value("${ticketrush.file-attente.cle-admission}") Resource fichierCle) throws IOException, ParseException, JOSEException {
        this.cle = ECKey.parse(fichierCle.getContentAsString(StandardCharsets.UTF_8));
        this.signataire = new ECDSASigner(cle);
    }

    @Override
    public String signer(String compte, UUID spectacleId, Instant emisLe, Instant expireLe) {
        JWTClaimsSet contenu = new JWTClaimsSet.Builder()
                .issuer(EMETTEUR)
                .subject(compte)
                .claim("vente", spectacleId.toString())
                .issueTime(Date.from(emisLe))
                .expirationTime(Date.from(expireLe))
                .jwtID(UUID.randomUUID().toString())
                .build();
        SignedJWT jeton = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(cle.getKeyID()).build(), contenu);
        try {
            jeton.sign(signataire);
        } catch (JOSEException erreur) {
            throw new IllegalStateException("Signature du jeton d'admission impossible", erreur);
        }
        return jeton.serialize();
    }
}
