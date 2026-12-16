import { appelerApi } from './client.js';

// API de la file d'attente (ADR 0010). Le compte est celui du jeton d'accès : rien d'autre à envoyer.
const chemin = (spectacleId) => `/api/file-attente/ventes/${spectacleId}`;

// Entrer deux fois ne change rien : la file renvoie la même place (Q13).
export function entrerDansLaFile(spectacleId) {
  return appelerApi(`${chemin(spectacleId)}/entree`, { methode: 'POST' });
}

// Place de l'acheteur : { etape, position, attenteEstimee, jetonAdmission }. Erreur 404 s'il n'est pas dans la file.
// Une fois admis, elle renvoie son jeton d'admission tant qu'il est valable (10 min) : l'écran de réservation
// peut le relire ici, sans le garder dans le navigateur (ADR 0012).
export function consulterPlace(spectacleId) {
  return appelerApi(`${chemin(spectacleId)}/position`);
}

// La durée arrive au format ISO 8601 (« PT1M40S ») ou en secondes, selon la configuration JSON du service.
export function enSecondes(duree) {
  if (typeof duree === 'number') {
    return duree;
  }
  const morceaux = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:([\d.]+)S)?$/.exec(duree ?? '');
  if (!morceaux) {
    return null;
  }
  return Number(morceaux[1] ?? 0) * 3600 + Number(morceaux[2] ?? 0) * 60 + Number(morceaux[3] ?? 0);
}

export function texteAttente(duree) {
  const secondes = enSecondes(duree);
  if (secondes === null) {
    return 'inconnue';
  }
  return secondes < 60 ? "moins d'une minute" : `environ ${Math.ceil(secondes / 60)} min`;
}

// Faut-il encore relire sa place ? Non s'il n'est pas dans la file (null), s'il est admis, ou si tout est vendu
// (étape FERMEE). Oui tant que la place n'est pas chargée (undefined).
export function attendSonTour(place) {
  return place !== null && !place?.jetonAdmission && place?.etape !== 'FERMEE';
}

// Délai avant de relire sa place, en millisecondes. Au pic, 50 000 acheteurs attendent (Q4) : plus l'attente est
// longue, moins on consulte souvent (le quart de l'attente, entre 2 et 30 s). Dans la salle d'attente, la position
// n'existe pas encore (tirage au sort à l'ouverture) : une consultation toutes les 10 s suffit.
export function delaiAvantConsultation(place) {
  if (place?.etape !== 'OUVERTE') {
    return 10_000;
  }
  const attente = enSecondes(place.attenteEstimee) ?? 0;
  return Math.min(30, Math.max(2, attente / 4)) * 1000;
}
