package fr.esgi.ticketrush.passerelle.infrastructure.securite;

import java.io.IOException;
import java.util.Date;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import fr.esgi.ticketrush.passerelle.domaine.MotifRefus;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongCounter;

/**
 * Jeton d'admission (ADR 0006, ADR 0010) : une demande de réservation sans jeton d'admission valide est refusée
 * en 403 et n'atteint pas la réservation (Q12, Q13). La passerelle n'a que la clé publique de la file d'attente.
 * Elle vérifie la signature, l'émetteur, l'expiration et le compte ; la vente est vérifiée par la réservation,
 * qui seule sait quelle vente est demandée.
 */
class FiltreJetonAdmission extends OncePerRequestFilter {

    static final String ENTETE = "Jeton-Admission";
    private static final String EMETTEUR = "file-attente";
    private static final Logger JOURNAL = LoggerFactory.getLogger(FiltreJetonAdmission.class);
    private static final AttributeKey<String> MOTIF = AttributeKey.stringKey("motif");
    /** Même règle de chemin que la route : le chemin est décodé avant d'être comparé (/api/%72eservations compris). */
    private static final RequestMatcher RESERVATIONS = PathPatternRequestMatcher.withDefaults().matcher("/api/reservations/**");

    private final ECDSAVerifier verificateur;
    private final LongCounter refus = GlobalOpenTelemetry.getMeter("ticketrush.passerelle")
            .counterBuilder("ticketrush.securite.refus")
            .setDescription("Requêtes refusées par la passerelle, par motif")
            .build();

    FiltreJetonAdmission(ECKey clePublique) throws JOSEException {
        this.verificateur = new ECDSAVerifier(clePublique);
    }

    /** Seules les demandes de réservation (pas les lectures) exigent un jeton d'admission. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest requete) {
        return HttpMethod.GET.matches(requete.getMethod()) || !RESERVATIONS.matches(requete);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest requete, HttpServletResponse reponse, FilterChain suite)
            throws ServletException, IOException {
        // Pas de jeton d'accès valide : on laisse passer, la règle « authenticated » répondra 401 (Q5).
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken acces)) {
            suite.doFilter(requete, reponse);
            return;
        }
        MotifRefus motif = motifDeRefus(requete.getHeader(ENTETE), acces.getToken().getSubject());
        if (motif != null) {
            refus.add(1, Attributes.of(MOTIF, motif.code()));
            JOURNAL.warn("Réservation refusée : motif={}, chemin={}", motif.code(), requete.getRequestURI());
            reponse.setStatus(HttpServletResponse.SC_FORBIDDEN);
            reponse.setContentType("application/problem+json");
            reponse.getWriter().write("{\"title\":\"Jeton d'admission invalide\",\"status\":403,"
                    + "\"detail\":\"Passez par la file d'attente avant de réserver.\"}");
            return;
        }
        suite.doFilter(requete, reponse);
    }

    /** Renvoie le motif du refus, ou null si le jeton d'admission est valide. Le jeton n'est jamais journalisé. */
    private MotifRefus motifDeRefus(String jeton, String compte) {
        if (jeton == null || jeton.isBlank()) {
            return MotifRefus.ADMISSION_ABSENTE;
        }
        try {
            SignedJWT jwt = SignedJWT.parse(jeton);
            if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(verificateur)) {
                return MotifRefus.ADMISSION_SIGNATURE;
            }
            JWTClaimsSet contenu = jwt.getJWTClaimsSet();
            if (!EMETTEUR.equals(contenu.getIssuer())) {
                return MotifRefus.ADMISSION_EMETTEUR;
            }
            if (contenu.getExpirationTime() == null || contenu.getExpirationTime().before(new Date())) {
                return MotifRefus.ADMISSION_EXPIREE;
            }
            if (!compte.equals(contenu.getSubject())) {
                return MotifRefus.ADMISSION_AUTRE_COMPTE;
            }
            return null;
        } catch (java.text.ParseException | JOSEException erreur) {
            return MotifRefus.ADMISSION_ILLISIBLE;
        }
    }
}
