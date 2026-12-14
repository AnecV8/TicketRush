// Prépare le test Q1 (zéro survente) : programme une vente de 5 000 places, attend que la réservation la connaisse,
// puis fabrique un jeton d'admission par acheteur, comme si la file d'attente les avait tous admis.
// On contourne la file exprès : Q1 mesure la réservation sous la pire charge, pas le débit d'admission (ADR 0010).
//
// Prérequis : pile lancée avec docker-compose.charge.yml, puis `node generer-jetons.mjs 50000` (jetons d'accès).
// Usage : node preparer-q1.mjs [places]      → écrit q1.json (vente, places, jetons d'admission)
import crypto from 'node:crypto';
import fs from 'node:fs';

const PASSERELLE = process.env.PASSERELLE || 'http://localhost:8080';
const KEYCLOAK = process.env.KEYCLOAK || 'http://localhost:8180';
const PLACES = Number(process.argv[2] ?? 5000);

const jetons = JSON.parse(fs.readFileSync(new URL('jetons.json', import.meta.url)));

// 1. L'organisateur programme la vente (vrai compte Keycloak).
const connexion = await fetch(`${KEYCLOAK}/realms/ticketrush/protocol/openid-connect/token`, {
  method: 'POST',
  body: new URLSearchParams({ grant_type: 'password', client_id: 'ticketrush-tests', username: 'organisateur1', password: 'organisateur1' }),
});
const organisateur = (await connexion.json()).access_token;
const ouverture = new Date(Date.now() + 60 * 1000);
const reponse = await fetch(`${PASSERELLE}/api/catalogue/spectacles`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${organisateur}` },
  body: JSON.stringify({
    titre: 'Test de charge Q1', lieu: 'Poste local', devise: 'EUR',
    debut: new Date(ouverture.getTime() + 24 * 3600 * 1000).toISOString(), ouvertureVente: ouverture.toISOString(),
    categories: [{ nom: 'fosse', prixCentimes: 4500, nombrePlaces: PLACES }],
  }),
});
if (reponse.status !== 201) {
  throw new Error(`Vente non programmée : ${reponse.status} ${await reponse.text()}`);
}
const venteId = (await reponse.json()).id;
console.log(`Vente ${venteId} programmée (${PLACES} places), attente de la réservation…`);

// 2. La réservation reçoit VenteProgrammee par Redpanda : on attend que le plan de salle soit complet.
let places = [];
for (let essai = 0; essai < 60 && places.length < PLACES; essai++) {
  await new Promise((r) => setTimeout(r, 1000));
  const plan = await fetch(`${PASSERELLE}/api/reservations/ventes/${venteId}/places`, { headers: { Authorization: `Bearer ${jetons[0]}` } });
  if (plan.ok) {
    places = (await plan.json()).map((p) => p.placeId);
  }
}
if (places.length < PLACES) {
  throw new Error(`La réservation ne connaît que ${places.length} places sur ${PLACES} après 60 s`);
}

// 3. Un jeton d'admission par acheteur, signé avec la clé de TEST de la file (dette D16), pour cette vente.
const jwk = JSON.parse(fs.readFileSync(new URL('../src/file-attente/src/main/resources/admission-test.jwk.json', import.meta.url)));
const cleFile = crypto.createPrivateKey({ key: jwk, format: 'jwk' });
const b64 = (objet) => Buffer.from(JSON.stringify(objet)).toString('base64url');
const maintenant = Math.floor(Date.now() / 1000);
const admissions = jetons.map((acces) => {
  const compte = JSON.parse(Buffer.from(acces.split('.')[1], 'base64url')).sub;
  const debut = `${b64({ alg: 'ES256', kid: jwk.kid })}.${b64({
    iss: 'file-attente', sub: compte, vente: venteId, jti: crypto.randomUUID(), iat: maintenant, exp: maintenant + 3600,
  })}`;
  return `${debut}.${crypto.sign('sha256', Buffer.from(debut), { key: cleFile, dsaEncoding: 'ieee-p1363' }).toString('base64url')}`;
});

fs.writeFileSync(new URL('q1.json', import.meta.url), JSON.stringify({ venteId, places, admissions }));
console.log(`q1.json écrit : ${places.length} places, ${admissions.length} jetons d'admission`);
