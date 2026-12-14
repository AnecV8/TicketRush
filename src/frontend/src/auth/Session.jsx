import { createContext, useContext } from 'react';
import { keycloak } from './keycloak.js';

const ContexteSession = createContext(null);

// Ce que les écrans ont besoin de savoir sur l'utilisateur, lu dans le jeton d'accès.
function lireSession() {
  const jeton = keycloak.tokenParsed;
  return {
    connecte: Boolean(keycloak.authenticated),
    nom: jeton?.preferred_username ?? null,
    roles: jeton?.realm_access?.roles ?? [],
    seConnecter: () => keycloak.login(),
    seDeconnecter: () => keycloak.logout({ redirectUri: `${window.location.origin}/` }),
  };
}

export function FournisseurSession({ children }) {
  return <ContexteSession.Provider value={lireSession()}>{children}</ContexteSession.Provider>;
}

export function useSession() {
  return useContext(ContexteSession);
}
