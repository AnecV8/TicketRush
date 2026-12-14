package fr.esgi.ticketrush.reservation.infrastructure.securite;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * La réservation revérifie le jeton d'accès reçu de la passerelle (zéro confiance, ADR 0006, §3) : toute requête
 * demande un jeton valide, et réserver ou payer demande le rôle « acheteur » du realm Keycloak. Le jeton d'admission
 * est vérifié en plus par VerificationAdmission.
 */
@Configuration
class ConfigurationSecurite {

    @Bean
    SecurityFilterChain filtreSecurite(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable()) // API sans cookie de session : jeton porteur à chaque requête
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(regles -> regles
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/reservations/**").hasRole("acheteur")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(serveur -> serveur.jwt(jwt -> jwt.jwtAuthenticationConverter(rolesKeycloak())))
                .build();
    }

    /** Keycloak place les rôles du realm dans realm_access.roles : on les traduit en ROLE_<rôle> pour Spring. */
    static JwtAuthenticationConverter rolesKeycloak() {
        JwtAuthenticationConverter convertisseur = new JwtAuthenticationConverter();
        convertisseur.setJwtGrantedAuthoritiesConverter(jwt -> {
            Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
            Object roles = realm == null ? List.of() : realm.getOrDefault("roles", List.of());
            return roles instanceof Collection<?> liste
                    ? liste.stream().map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role)).toList()
                    : List.<GrantedAuthority>of();
        });
        return convertisseur;
    }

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
