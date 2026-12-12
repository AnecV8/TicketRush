// Scénario Q4 : 50 000 acheteurs arrivent dans la file d'attente dans la minute qui suit l'ouverture.
// Mesure : position et temps d'attente reçus en moins de 2 s (p95), moins de 1 % d'erreurs.
//
// Prérequis : la pile lancée (docker compose), puis `node generer-jetons.mjs 50000`. Voir README.md.
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';
import { SharedArray } from 'k6/data';

const PASSERELLE = __ENV.PASSERELLE || 'http://localhost:8080';
// Adresse de la file d'attente : par défaut, à travers la passerelle (le cas réel).
const FILE = __ENV.FILE || PASSERELLE;
const KEYCLOAK = __ENV.KEYCLOAK || 'http://localhost:8180';
const ACHETEURS = Number(__ENV.ACHETEURS || 50000);
const DELAI_OUVERTURE = 40; // secondes entre la programmation de la vente et son ouverture

// Un jeton par acheteur, chacun d'un compte différent (un compte = une position, Q13).
const jetons = new SharedArray('jetons', () => JSON.parse(open('./jetons.json')));

export const options = {
  setupTimeout: '120s',
  scenarios: {
    pic: {
      executor: 'constant-arrival-rate',
      rate: ACHETEURS,
      timeUnit: '1m',
      duration: '1m',
      preAllocatedVUs: 500,
      maxVUs: 3000,
      startTime: `${DELAI_OUVERTURE + 5}s`, // on attend l'ouverture de la vente
    },
  },
  thresholds: {
    'http_req_duration{nom:entree}': ['p(95)<2000'],
    'http_req_failed{nom:entree}': ['rate<0.01'],
    // Arrivées que k6 n'a pas pu lancer (plus d'acheteur virtuel libre) : elles ne sont pas des erreurs HTTP.
    dropped_iterations: ['count==0'],
  },
};

// Avant le pic : l'organisateur programme une vente qui ouvre dans 40 s, puis on attend que la file la connaisse.
export function setup() {
  const connexion = http.post(`${KEYCLOAK}/realms/ticketrush/protocol/openid-connect/token`, {
    grant_type: 'password', client_id: 'ticketrush-tests', username: 'organisateur1', password: 'organisateur1',
  });
  const jetonOrganisateur = connexion.json('access_token');

  const ouverture = new Date(Date.now() + DELAI_OUVERTURE * 1000);
  const vente = http.post(`${PASSERELLE}/api/catalogue/spectacles`, JSON.stringify({
    titre: 'Test de charge Q4',
    lieu: 'Poste local',
    debut: new Date(ouverture.getTime() + 24 * 3600 * 1000).toISOString(),
    ouvertureVente: ouverture.toISOString(),
    devise: 'EUR',
    categories: [{ nom: 'fosse', prixCentimes: 4500, nombrePlaces: 5000 }],
  }), { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${jetonOrganisateur}` } });
  if (vente.status !== 201) {
    throw new Error(`Vente non programmée : ${vente.status} ${vente.body}`);
  }
  const venteId = vente.json('id');

  // La sonde (dernier jeton) entre en salle d'attente : 404 tant que la file n'a pas lu VenteProgrammee.
  const sonde = { headers: { Authorization: `Bearer ${jetons[jetons.length - 1]}` } };
  for (let essai = 0; essai < 60; essai++) {
    if (http.post(`${FILE}/api/file-attente/ventes/${venteId}/entree`, null, sonde).status === 200) {
      return { venteId };
    }
    sleep(1);
  }
  throw new Error('La file d\'attente n\'a pas reçu la vente en 60 s');
}

// Un acheteur : il entre dans la file, et un sur cinq recharge sa page (consulte sa position).
export default function ({ venteId }) {
  const i = exec.scenario.iterationInTest % (jetons.length - 1);
  const parametres = { headers: { Authorization: `Bearer ${jetons[i]}` }, tags: { nom: 'entree' } };
  const reponse = http.post(`${FILE}/api/file-attente/ventes/${venteId}/entree`, null, parametres);
  check(reponse, {
    'entrée acceptée (200)': (r) => r.status === 200,
    'position et attente reçues': (r) => r.status === 200 && r.json('position') > 0 && r.json('attenteEstimee') !== null,
  });
  if (i % 5 === 0) {
    sleep(1);
    http.get(`${FILE}/api/file-attente/ventes/${venteId}/position`,
      { headers: { Authorization: `Bearer ${jetons[i]}` }, tags: { nom: 'recharge' } });
  }
}
