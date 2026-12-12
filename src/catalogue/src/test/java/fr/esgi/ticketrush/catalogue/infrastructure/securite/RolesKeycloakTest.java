package fr.esgi.ticketrush.catalogue.infrastructure.securite;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class RolesKeycloakTest {

    static Jwt jeton(Map<String, Object> revendications) {
        Jwt.Builder jeton = Jwt.withTokenValue("x").header("alg", "RS256").subject("u")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300));
        revendications.forEach(jeton::claim);
        return jeton.build();
    }

    @Test
    void traduit_les_roles_du_realm_en_roles_spring() {
        var authentification = ConfigurationSecurite.rolesKeycloak()
                .convert(jeton(Map.of("realm_access", Map.of("roles", List.of("organisateur", "acheteur")))));
        assertThat(authentification.getAuthorities()).extracting(GrantedAuthority::getAuthority).filteredOn(a -> a.startsWith("ROLE_"))
                .containsExactlyInAnyOrder("ROLE_organisateur", "ROLE_acheteur");
    }

    @Test
    void aucun_role_si_le_jeton_n_en_porte_pas() {
        assertThat(ConfigurationSecurite.rolesKeycloak().convert(jeton(Map.of("scope", "openid"))).getAuthorities())
                .extracting(GrantedAuthority::getAuthority).noneMatch(a -> a.startsWith("ROLE_"));
    }
}
