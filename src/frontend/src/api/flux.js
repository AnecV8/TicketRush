import { keycloak } from '../auth/keycloak.js';
import { ErreurApi } from './client.js';

// Lecteur de flux Server-Sent Events (SSE) avec le jeton d'accès.
// EventSource, l'API du navigateur pour SSE, ne peut pas envoyer l'en-tête Authorization :
// on lit donc la réponse de fetch au fil de l'eau, et on découpe nous-mêmes les événements.

/** Découpe un texte SSE en événements complets ; renvoie aussi le reste, encore incomplet. */
export function decouperEvenements(tampon) {
  const blocs = tampon.replace(/\r\n?/g, '\n').split('\n\n');
  const reste = blocs.pop();
  const evenements = [];
  for (const bloc of blocs) {
    let nom = 'message';
    const donnees = [];
    for (const ligne of bloc.split('\n')) {
      if (ligne === '' || ligne.startsWith(':')) continue; // ligne vide ou commentaire
      const separateur = ligne.indexOf(':');
      const champ = separateur === -1 ? ligne : ligne.slice(0, separateur);
      const valeur = separateur === -1 ? '' : ligne.slice(separateur + 1).replace(/^ /, '');
      if (champ === 'event') nom = valeur;
      if (champ === 'data') donnees.push(valeur);
    }
    if (donnees.length > 0) evenements.push({ nom, donnees: donnees.join('\n') });
  }
  return { evenements, reste };
}

const MESSAGES = {
  403: 'Accès refusé.',
  404: 'Ce spectacle n\'existe pas, ou vous n\'en êtes pas l\'organisateur.',
  502: 'Tableau de bord indisponible pour le moment.',
};

// kc et envoyer sont remplaçables pour les tests, comme dans client.js.
export function creerLecteurFlux(kc, envoyer) {
  /**
   * Ouvre le flux et appelle surEvenement(nom, donnees) pour chaque événement reçu.
   * Se termine quand le serveur ferme le flux : l'analytique le ferme à l'expiration du jeton (ADR 0007),
   * et l'appelant le rouvre avec un jeton renouvelé.
   */
  return async function lireFlux(chemin, { signal, surEvenement }) {
    const entetes = { Accept: 'text/event-stream' };
    if (kc.authenticated) {
      try {
        await kc.updateToken(30);
      } catch {
        kc.login();
        throw new ErreurApi(401, 'Connexion nécessaire.');
      }
      entetes.Authorization = `Bearer ${kc.token}`;
    }

    const reponse = await envoyer(chemin, { headers: entetes, signal });
    if (reponse.status === 401) {
      kc.login();
      throw new ErreurApi(401, 'Connexion nécessaire.');
    }
    if (!reponse.ok) {
      throw new ErreurApi(reponse.status, MESSAGES[reponse.status] ?? `Erreur ${reponse.status}.`);
    }

    const lecteur = reponse.body.getReader();
    const decodeur = new TextDecoder();
    let tampon = '';
    for (;;) {
      const { value, done } = await lecteur.read();
      if (done) return;
      tampon += decodeur.decode(value, { stream: true });
      const { evenements, reste } = decouperEvenements(tampon);
      tampon = reste;
      for (const evenement of evenements) surEvenement(evenement.nom, evenement.donnees);
    }
  };
}

export const lireFlux = creerLecteurFlux(keycloak, (...arguments_) => fetch(...arguments_));
