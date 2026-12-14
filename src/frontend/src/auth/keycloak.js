import Keycloak from 'keycloak-js';

// Client public « ticketrush-web » du realm : code d'autorisation avec PKCE, sans secret (ADR 0006).
// Les jetons restent en mémoire, jamais dans le stockage du navigateur.
export const keycloak = new Keycloak({
  url: import.meta.env.VITE_KEYCLOAK_URL || 'http://localhost:8180',
  realm: 'ticketrush',
  clientId: 'ticketrush-web',
});

// Au chargement, on regarde sans redirection si l'utilisateur a déjà une session Keycloak.
export function demarrerConnexion() {
  return keycloak.init({
    onLoad: 'check-sso',
    pkceMethod: 'S256',
    silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
    checkLoginIframe: false,
  });
}
