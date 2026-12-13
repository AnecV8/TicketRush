// Prépare le test « robot » (Q13) : des jetons d'admission invalides pour le compte acheteur1.
// La clé de test de la file d'attente est dans le dépôt (dette D16) : on s'en sert pour fabriquer un jeton
// bien signé mais expiré, ou émis pour un autre compte. Le jeton « falsifié » est signé par une autre clé.
//
// Usage : node generer-jetons-robot.mjs   (Keycloak doit tourner, sur http://localhost:8180)
import crypto from 'node:crypto';
import fs from 'node:fs';

const keycloak = 'http://localhost:8180/realms/ticketrush/protocol/openid-connect/token';
const reponse = await fetch(keycloak, {
  method: 'POST',
  body: new URLSearchParams({ grant_type: 'password', client_id: 'ticketrush-tests', username: 'acheteur1', password: 'acheteur1' }),
});
const acces = (await reponse.json()).access_token;
const compte = JSON.parse(Buffer.from(acces.split('.')[1], 'base64url')).sub;

const jwk = JSON.parse(fs.readFileSync(new URL('../src/file-attente/src/main/resources/admission-test.jwk.json', import.meta.url)));
const cleFile = crypto.createPrivateKey({ key: jwk, format: 'jwk' });
const autreCle = crypto.generateKeyPairSync('ec', { namedCurve: 'P-256' }).privateKey;

const b64 = (objet) => Buffer.from(JSON.stringify(objet)).toString('base64url');
function jeton(cle, contenu) {
  const debut = `${b64({ alg: 'ES256', kid: jwk.kid })}.${b64(contenu)}`;
  const signature = crypto.sign('sha256', Buffer.from(debut), { key: cle, dsaEncoding: 'ieee-p1363' });
  return `${debut}.${signature.toString('base64url')}`;
}
const maintenant = Math.floor(Date.now() / 1000);
const valide = { iss: 'file-attente', sub: compte, vente: crypto.randomUUID(), jti: crypto.randomUUID(), exp: maintenant + 3600 };

const jetons = {
  expire: jeton(cleFile, { ...valide, exp: maintenant - 60 }),
  autreCompte: jeton(cleFile, { ...valide, sub: crypto.randomUUID() }),
  falsifie: jeton(autreCle, valide),
  autreEmetteur: jeton(cleFile, { ...valide, iss: 'robot' }),
  illisible: 'pas-un-jeton',
};
fs.writeFileSync(new URL('jetons-robot.json', import.meta.url), JSON.stringify(jetons, null, 2));
console.log(`5 jetons d'admission invalides pour acheteur1 écrits dans load-tests/jetons-robot.json`);
