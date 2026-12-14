// Essai de bout en bout de la partie Vente, à lancer à la main (démonstration, vérification après un changement).
// 1. organisateur1 programme une vente de 10 places ; 2. on attend que la réservation la connaisse ;
// 3. acheteur1 réserve 2 places puis paie ; 4. il retente l'une des places vendues : 409 attendu.
// Le jeton d'admission est fabriqué avec la clé de TEST de la file (dette D16), comme dans generer-jetons-robot.mjs.
//
// Usage (pile lancée avec docker compose) : node load-tests/essai-vente.mjs
import crypto from 'node:crypto';
import fs from 'node:fs';

const PASSERELLE = process.env.PASSERELLE || 'http://localhost:8080';
const KEYCLOAK = process.env.KEYCLOAK || 'http://localhost:8180';

async function jeton(compte) {
  const r = await fetch(`${KEYCLOAK}/realms/ticketrush/protocol/openid-connect/token`, {
    method: 'POST',
    body: new URLSearchParams({ grant_type: 'password', client_id: 'ticketrush-tests', username: compte, password: compte }),
  });
  return (await r.json()).access_token;
}
async function appeler(methode, chemin, acces, corps, entetes = {}) {
  const r = await fetch(`${PASSERELLE}${chemin}`, {
    method: methode,
    headers: { Authorization: `Bearer ${acces}`, 'Content-Type': 'application/json', ...entetes },
    body: corps ? JSON.stringify(corps) : undefined,
  });
  const texte = await r.text();
  return { statut: r.status, corps: texte ? JSON.parse(texte) : null };
}

const organisateur = await jeton('organisateur1');
const acheteur = await jeton('acheteur1');
const compte = JSON.parse(Buffer.from(acheteur.split('.')[1], 'base64url')).sub;

const ouverture = new Date(Date.now() + 60 * 1000);
const vente = await appeler('POST', '/api/catalogue/spectacles', organisateur, {
  titre: 'Essai de vente', lieu: 'Poste local', devise: 'EUR', ouvertureVente: ouverture.toISOString(),
  debut: new Date(ouverture.getTime() + 24 * 3600 * 1000).toISOString(),
  categories: [{ nom: 'fosse', prixCentimes: 4500, nombrePlaces: 10 }],
});
console.log(`1. Vente programmée : ${vente.statut} ${vente.corps?.id}`);
const venteId = vente.corps.id;

let plan = { statut: 404 };
for (let i = 0; i < 30 && plan.statut !== 200; i++) {
  await new Promise((r) => setTimeout(r, 1000));
  plan = await appeler('GET', `/api/reservations/ventes/${venteId}/places`, acheteur);
}
console.log(`2. Plan de salle reçu par la réservation : ${plan.statut}, ${plan.corps?.length ?? 0} places`);

const jwk = JSON.parse(fs.readFileSync(new URL('../src/file-attente/src/main/resources/admission-test.jwk.json', import.meta.url)));
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
const maintenant = Math.floor(Date.now() / 1000);
const debut = `${b64({ alg: 'ES256', kid: jwk.kid })}.${b64({ iss: 'file-attente', sub: compte, vente: venteId, jti: crypto.randomUUID(), exp: maintenant + 600 })}`;
const admission = `${debut}.${crypto.sign('sha256', Buffer.from(debut), { key: crypto.createPrivateKey({ key: jwk, format: 'jwk' }), dsaEncoding: 'ieee-p1363' }).toString('base64url')}`;
const avecAdmission = { 'Jeton-Admission': admission };

const places = plan.corps.slice(0, 2).map((p) => p.placeId);
const reservation = await appeler('POST', '/api/reservations', acheteur, { spectacleId: venteId, placeIds: places }, avecAdmission);
console.log(`3. Réservation de 2 places : ${reservation.statut} ${reservation.corps?.statut ?? reservation.corps?.detail}`);

const paiement = await appeler('POST', `/api/reservations/${reservation.corps.id}/paiement`, acheteur, null, avecAdmission);
console.log(`4. Paiement : ${paiement.statut} ${paiement.corps?.statut ?? paiement.corps?.detail} (402 = refus simulé, 10 % du temps)`);

const encore = await appeler('POST', '/api/reservations', acheteur, { spectacleId: venteId, placeIds: [places[0]] }, avecAdmission);
console.log(`5. Même place une 2e fois : ${encore.statut} (409 attendu si le paiement est passé : place déjà prise)`);

const sansAdmission = await appeler('POST', '/api/reservations', acheteur, { spectacleId: venteId, placeIds: [plan.corps[5].placeId] });
console.log(`6. Sans jeton d'admission : ${sansAdmission.statut} (403 attendu)`);
