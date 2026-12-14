import { keycloak } from '../auth/keycloak.js';

export class ErreurApi extends Error {
  constructor(statut, message) {
    super(message);
    this.statut = statut;
  }
}

const MESSAGES = {
  401: 'Connexion nécessaire.',
  403: 'Accès refusé.',
  404: 'Introuvable.',
  502: 'Service indisponible, réessayez dans un instant.',
};

// Tous les appels passent par /api/** : la passerelle est le seul point d'entrée (ADR 0004).
// kc et envoyer sont remplaçables pour les tests.
export function creerClientApi(kc, envoyer) {
  return async function appelerApi(chemin, { methode = 'GET', corps, jetonAdmission, cleIdempotence } = {}) {
    const entetes = { Accept: 'application/json' };
    if (kc.authenticated) {
      // Le jeton d'accès ne dure que 5 min (ADR 0006) : on le renouvelle s'il expire dans moins de 30 s.
      try {
        await kc.updateToken(30);
      } catch {
        kc.login();
        throw new ErreurApi(401, MESSAGES[401]);
      }
      entetes.Authorization = `Bearer ${kc.token}`;
    }
    if (jetonAdmission) {
      entetes['Jeton-Admission'] = jetonAdmission;
    }
    if (cleIdempotence) {
      // Rejouer la même demande ne crée rien de plus (réservation, ADR 0014).
      entetes['Idempotency-Key'] = cleIdempotence;
    }
    if (corps !== undefined) {
      entetes['Content-Type'] = 'application/json';
    }

    const reponse = await envoyer(chemin, {
      method: methode,
      headers: entetes,
      body: corps === undefined ? undefined : JSON.stringify(corps),
    });

    if (reponse.status === 401) {
      kc.login();
      throw new ErreurApi(401, MESSAGES[401]);
    }
    if (!reponse.ok) {
      throw new ErreurApi(reponse.status, await lireMessage(reponse));
    }
    if (reponse.status === 204) {
      return null;
    }
    return (reponse.headers.get('Content-Type') ?? '').includes('json') ? reponse.json() : reponse.text();
  };
}

// Les services répondent en « problem details » (title, detail) : on affiche le detail s'il existe.
async function lireMessage(reponse) {
  try {
    const probleme = await reponse.json();
    if (probleme?.detail || probleme?.title) {
      return probleme.detail || probleme.title;
    }
  } catch {
    // Pas de corps JSON : message par défaut.
  }
  return MESSAGES[reponse.status] ?? `Erreur ${reponse.status}.`;
}

export const appelerApi = creerClientApi(keycloak, (...arguments_) => fetch(...arguments_));
