// Scénario Q1 (zéro survente) et Q2 (latence de réservation) : 50 000 acheteurs tentent d'acheter 5 000 places.
// Chacun choisit 1 ou 2 places au hasard parmi toutes : beaucoup se disputent les mêmes places, c'est voulu.
// S'il obtient ses places (201), il paie ; sinon (409), il abandonne. Un sur dix réessaie avec d'autres places.
// Mesures : p95 de la réservation < 1 s (Q2) ; ensuite verifier-q1.sql contrôle en base qu'aucune place n'est vendue deux fois.
//
// Prérequis : node generer-jetons.mjs 50000, puis node preparer-q1.mjs. Voir README.md.
import http from 'k6/http';
import exec from 'k6/execution';
import { check } from 'k6';
import { SharedArray } from 'k6/data';

// Par défaut à travers la passerelle (le cas réel) ; -e CIBLE=http://reservation:8080 vise la réservation seule.
const CIBLE = __ENV.CIBLE || __ENV.PASSERELLE || 'http://localhost:8080';
const ACHETEURS = Number(__ENV.ACHETEURS || 50000);
const PAR_SECONDE = Number(__ENV.PAR_SECONDE || 500);

const jetons = new SharedArray('jetons', () => JSON.parse(open('./jetons.json')));
const q1 = new SharedArray('q1', () => [JSON.parse(open('./q1.json'))]);

export const options = {
  scenarios: {
    vente: {
      executor: 'constant-arrival-rate',
      rate: PAR_SECONDE,
      timeUnit: '1s',
      duration: `${Math.ceil(ACHETEURS / PAR_SECONDE)}s`,
      preAllocatedVUs: 300,
      maxVUs: 2000,
    },
  },
  thresholds: {
    'http_req_duration{nom:reserver}': ['p(95)<1000'],
    // Seules les erreurs serveur comptent : un 409 (place déjà prise) est une réponse normale au pic.
    'checks{nom:reserver}': ['rate>0.99'],
    dropped_iterations: ['count==0'],
  },
};

function reserver(acces, admission, places, cle) {
  return http.post(`${CIBLE}/api/reservations`, JSON.stringify({ spectacleId: q1[0].venteId, placeIds: places }), {
    headers: {
      'Content-Type': 'application/json', Authorization: `Bearer ${acces}`, 'Jeton-Admission': admission, 'Idempotency-Key': cle,
    },
    tags: { nom: 'reserver' },
  });
}

function auHasard(nombre) {
  const toutes = q1[0].places;
  const choisies = new Set();
  while (choisies.size < nombre) {
    choisies.add(toutes[Math.floor(Math.random() * toutes.length)]);
  }
  return [...choisies];
}

export default function () {
  const i = exec.scenario.iterationInTest % ACHETEURS + 1; // le jeton 0 sert au plan de salle
  const acces = jetons[i];
  const admission = q1[0].admissions[i];

  let reponse = reserver(acces, admission, auHasard(1 + Math.floor(Math.random() * 2)), `${i}-1`);
  if (reponse.status === 409 && Math.random() < 0.1) {
    reponse = reserver(acces, admission, auHasard(1), `${i}-2`);
  }
  check(reponse, { 'réservée ou déjà prise': (r) => r.status === 201 || r.status === 409 }, { nom: 'reserver' });

  if (reponse.status === 201) {
    const paiement = http.post(`${CIBLE}/api/reservations/${reponse.json('id')}/paiement`, null, {
      headers: { Authorization: `Bearer ${acces}`, 'Jeton-Admission': admission },
      tags: { nom: 'payer' },
    });
    // 200 confirmée, 402 refusée par le prestataire (10 % par défaut), 503 prestataire indisponible.
    check(paiement, { 'paiement traité': (r) => [200, 402, 503].includes(r.status) }, { nom: 'payer' });
  }
}
