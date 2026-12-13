// Fonction de fitness « performance » (job CI « Performance ») : seuil de Q14 sur la lecture du catalogue.
// Charge légère et constante, à travers la passerelle : 50 lectures par seconde pendant 1 min, après 20 s
// d'échauffement des JVM. Le but est de détecter une régression, pas de reproduire le pic (voir README.md).
//
// Prérequis : passerelle, catalogue et leurs dépendances lancés (docker compose up -d --wait passerelle catalogue).
import http from 'k6/http';
import { check } from 'k6';

const PASSERELLE = __ENV.PASSERELLE || 'http://localhost:8080';
const KEYCLOAK = __ENV.KEYCLOAK || 'http://localhost:8180';
// Q14 : p95 < 300 ms. Modifiable pour vérifier que le job échoue bien (-e SEUIL_P95=5).
const SEUIL_P95 = Number(__ENV.SEUIL_P95 || 300);

export const options = {
  scenarios: {
    // Juste après le démarrage, les JVM ne sont pas optimisées (README.md, « Démarrage à froid ») : non mesuré.
    echauffement: {
      executor: 'constant-arrival-rate',
      rate: 20, timeUnit: '1s', duration: '20s',
      preAllocatedVUs: 10, maxVUs: 50,
    },
    mesure: {
      executor: 'constant-arrival-rate',
      rate: 50, timeUnit: '1s', duration: '1m',
      preAllocatedVUs: 20, maxVUs: 100,
      startTime: '20s',
    },
  },
  thresholds: {
    'http_req_duration{scenario:mesure}': [`p(95)<${SEUIL_P95}`],
    'http_req_failed{scenario:mesure}': ['rate<0.01'],
    'checks{scenario:mesure}': ['rate>0.99'],
    // Lectures que k6 n'a pas pu lancer faute d'utilisateur virtuel libre : un service lent les cache.
    'dropped_iterations{scenario:mesure}': ['count==0'],
  },
};

// Un spectacle à lire : programmé par l'organisateur, vente ouverte dans une heure.
export function setup() {
  const connexion = http.post(`${KEYCLOAK}/realms/ticketrush/protocol/openid-connect/token`, {
    grant_type: 'password', client_id: 'ticketrush-tests', username: 'organisateur1', password: 'organisateur1',
  });
  if (connexion.status !== 200) {
    throw new Error(`Connexion de organisateur1 refusée : ${connexion.status} ${connexion.body}`);
  }
  const ouverture = new Date(Date.now() + 3600 * 1000);
  const spectacle = http.post(`${PASSERELLE}/api/catalogue/spectacles`, JSON.stringify({
    titre: 'Fonction de fitness Q14',
    lieu: 'Runner de la CI',
    debut: new Date(ouverture.getTime() + 24 * 3600 * 1000).toISOString(),
    ouvertureVente: ouverture.toISOString(),
    devise: 'EUR',
    categories: [{ nom: 'fosse', prixCentimes: 4500, nombrePlaces: 5000 }],
  }), { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${connexion.json('access_token')}` } });
  if (spectacle.status !== 201) {
    throw new Error(`Spectacle non programmé : ${spectacle.status} ${spectacle.body}`);
  }
  return { id: spectacle.json('id') };
}

// Un visiteur anonyme lit la fiche du spectacle ; un sur cinq affiche aussi la liste des spectacles à venir.
export default function ({ id }) {
  const fiche = http.get(`${PASSERELLE}/api/catalogue/spectacles/${id}`, { tags: { nom: 'fiche' } });
  check(fiche, { 'fiche lue (200)': (r) => r.status === 200 && r.json('id') === id });
  if (Math.random() < 0.2) {
    const liste = http.get(`${PASSERELLE}/api/catalogue/spectacles`, { tags: { nom: 'liste' } });
    check(liste, { 'liste lue (200)': (r) => r.status === 200 });
  }
}
