package fr.esgi.ticketrush.passerelle.infrastructure.securite;

import static org.springframework.security.config.Customizer.withDefaults;

import jakarta.servlet.DispatcherType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.ECKey;

/**
 * Vérification du jeton d'accès à la passerelle (ADR 0006) : une requête sans jeton valide est refusée en 401
 * et n'est jamais transmise au service (Q5). Seule la lecture du catalogue est publique.
 */
@Configuration
class ConfigurationSecurite {

    @Bean
    SecurityFilterChain filtreSecurite(HttpSecurity http, PointEntreeRefus pointEntree,
                                       @Value("${ticketrush.securite.cle-admission-publique}") Resource cleAdmission) throws Exception {
        return http
                .csrf(csrf -> csrf.disable()) // API sans cookie de session : jeton porteur à chaque requête
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(regles -> regles
                        // La page d'erreur interne de Spring doit rester accessible : sinon une panne d'un service
                        // en aval (route publique comprise) se transformerait en faux 401.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/catalogue/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(serveur -> serveur
                        .jwt(withDefaults())
                        .authenticationEntryPoint(pointEntree))
                .exceptionHandling(erreurs -> erreurs.authenticationEntryPoint(pointEntree))
                // Après la vérification du jeton d'accès : le compte est alors connu (ADR 0006, ADR 0010).
                .addFilterAfter(new FiltreJetonAdmission(lireCle(cleAdmission)), BearerTokenAuthenticationFilter.class)
                .build();
    }

    /** Clé publique de la file d'attente, donnée par configuration au démarrage (ADR 0006). */
    private static ECKey lireCle(Resource fichier) throws IOException, ParseException, JOSEException {
        return ECKey.parse(fichier.getContentAsString(StandardCharsets.UTF_8)).toPublicJWK();
    }

    /**
     * Les clés publiques sont lues une fois puis gardées en cache : vérification locale, sans appel réseau par requête (Q2).
     */
    @Bean
    JwtDecoder decodeurJwt(@Value("${ticketrush.securite.jwk-set-uri}") String jwkSetUri,
                           @Value("${ticketrush.securite.emetteur}") String emetteur,
                           @Value("${ticketrush.securite.audience}") String audience) {
        NimbusJwtDecoder decodeur = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        OAuth2TokenValidator<Jwt> audienceAttendue = jwt -> jwt.getAudience() != null && jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Audience inattendue (audience)", null));
        decodeur.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(emetteur), audienceAttendue));
        return decodeur;
    }
}
