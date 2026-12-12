// Q13 : un robot ouvre 1 000 sessions avec le même compte, puis présente des jetons d'admission invalides.
// Mesure attendue (section 10) : 1 000 sessions ramenées à 1 position ; 100 % des jetons invalides refusés.
// La position unique se vérifie ensuite sur les événements de la file (verifier-q13.mjs).
import http from 'k6/http';
import { check, sleep } from 'k6';

const PASSERELLE = __ENV.PASSERELLE || 'http://localhost:8080';
const KEYCLOAK = __ENV.KEYCLOAK || 'http://localhost:8180';
const DELAI_OUVERTURE = 30; // secondes entre la programmation de la vente et son ouverture
const invalides = JSON.parse(open('./jetons-robot.json'));

export const options = {
  scenarios: {
    // 1 000 sessions du même compte (100 en même temps), en salle d'attente : chacune après la première est
    // ramenée à la position existante (EntreeEnDoubleRamenee).
    robot: { executor: 'shared-iterations', exec: 'robot', vus: 100, iterations: 1000, startTime: '5s' },
    // Chaque jeton d'admission invalide (et l'absence de jeton) présenté 200 fois pour réserver.
    jetons: { executor: 'per-vu-iterations', exec: 'jetonsInvalides', vus: 10, iterations: 20, startTime: `${DELAI_OUVERTURE + 5}s` },
  },
  thresholds: {
    'checks{scenario:robot}': ['rate==1'],
    'checks{scenario:jetons}': ['rate==1'],
  },
};

function connexion(compte) {
  const reponse = http.post(`${KEYCLOAK}/realms/ticketrush/protocol/openid-connect/token`, {
    grant_type: 'password', client_id: 'ticketrush-tests', username: compte, password: compte,
  });
  return reponse.json('access_token');
}

export function setup() {
  const ouverture = new Date(Date.now() + DELAI_OUVERTURE * 1000);
  const vente = http.post(`${PASSERELLE}/api/catalogue/spectacles`, JSON.stringify({
    titre: 'Test robot Q13',
    lieu: 'Poste local',
    debut: new Date(ouverture.getTime() + 24 * 3600 * 1000).toISOString(),
    ouvertureVente: ouverture.toISOString(),
    devise: 'EUR',
    categories: [{ nom: 'fosse', prixCentimes: 4500, nombrePlaces: 100 }],
  }), { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${connexion('organisateur1')}` } });
  if (vente.status !== 201) {
    throw new Error(`Vente non programmée : ${vente.status} ${vente.body}`);
  }
  const venteId = vente.json('id');
  const robot = connexion('acheteur1');

  // Attendre que la file connaisse la vente (le robot entre une première fois, en salle d'attente).
  for (let essai = 0; essai < 60; essai++) {
    const entree = http.post(`${PASSERELLE}/api/file-attente/ventes/${venteId}/entree`, null,
      { headers: { Authorization: `Bearer ${robot}` } });
    if (entree.status === 200) {
      console.log(`Vente ${venteId}`);
      return { venteId, robot };
    }
    sleep(1);
  }
  throw new Error('La file d\'attente n\'a pas reçu la vente en 60 s');
}

export function robot({ venteId, robot }) {
  const reponse = http.post(`${PASSERELLE}/api/file-attente/ventes/${venteId}/entree`, null,
    { headers: { Authorization: `Bearer ${robot}` } });
  check(reponse, { 'session acceptée sans nouvelle position (200)': (r) => r.status === 200 });
}

export function jetonsInvalides({ venteId, robot }) {
  for (const [nom, jeton] of Object.entries(invalides)) {
    const reponse = http.post(`${PASSERELLE}/api/reservations`, JSON.stringify({ venteId }), {
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${robot}`, 'Jeton-Admission': jeton },
      tags: { jeton: nom },
    });
    check(reponse, { 'jeton d\'admission invalide refusé (403)': (r) => r.status === 403 });
  }
  // Sans jeton d'admission du tout.
  const sans = http.post(`${PASSERELLE}/api/reservations`, JSON.stringify({ venteId }), {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${robot}` }, tags: { jeton: 'absent' },
  });
  check(sans, { 'jeton d\'admission invalide refusé (403)': (r) => r.status === 403 });
}
