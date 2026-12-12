package fr.esgi.ticketrush.passerelle.infrastructure.securite;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.passerelle.domaine.MotifRefus;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongCounter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Répond 401 à toute requête refusée, après l'avoir journalisée et comptée (ADR 0006, Q13).
 * Le jeton lui-même n'est jamais journalisé (section 8).
 */
@Component
class PointEntreeRefus implements AuthenticationEntryPoint {

    private static final Logger JOURNAL = LoggerFactory.getLogger(PointEntreeRefus.class);
    private static final AttributeKey<String> MOTIF = AttributeKey.stringKey("motif");

    private final AuthenticationEntryPoint reponse401 = new BearerTokenAuthenticationEntryPoint();
    private final LongCounter refus = GlobalOpenTelemetry.getMeter("ticketrush.passerelle")
            .counterBuilder("ticketrush.securite.refus")
            .setDescription("Requêtes refusées par la passerelle, par motif")
            .build();

    @Override
    public void commence(HttpServletRequest requete, HttpServletResponse reponse, AuthenticationException erreur)
            throws IOException, jakarta.servlet.ServletException {
        String entete = requete.getHeader("Authorization");
        boolean jetonPresent = entete != null && entete.startsWith("Bearer ");
        MotifRefus motif = MotifRefus.depuis(jetonPresent, messageComplet(erreur));
        refus.add(1, Attributes.of(MOTIF, motif.code()));
        JOURNAL.warn("Requête refusée : motif={}, méthode={}, chemin={}", motif.code(), requete.getMethod(), requete.getRequestURI());
        reponse401.commence(requete, reponse, erreur);
    }

    private static String messageComplet(Throwable erreur) {
        StringBuilder message = new StringBuilder();
        for (Throwable e = erreur; e != null; e = e.getCause()) {
            message.append(e.getMessage()).append(' ');
        }
        return message.toString();
    }
}
