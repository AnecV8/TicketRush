// Génère N jetons d'accès d'acheteurs, tous de comptes différents, signés avec la clé de TEST importée
// dans le realm (dette D12). Keycloak publie la clé publique : la passerelle et les services les acceptent
// comme des jetons Keycloak. Créer 50 000 comptes dans Keycloak et leur demander un jeton prendrait trop de temps.
//
// Usage : node generer-jetons.mjs [nombre]   (Keycloak doit tourner, sur http://localhost:8180)
import crypto from 'node:crypto';
import fs from 'node:fs';

const nombre = Number(process.argv[2] ?? 50000);
const emetteur = 'http://localhost:8180/realms/ticketrush';
const cle = crypto.createPrivateKey(fs.readFileSync(new URL('cle-charge-test.pem', import.meta.url)));

// L'identifiant (kid) de la clé est celui que Keycloak lui a donné : on le retrouve dans ses clés publiques.
const n = crypto.createPublicKey(cle).export({ format: 'jwk' }).n;
const { keys } = await (await fetch(`${emetteur}/protocol/openid-connect/certs`)).json();
const kid = keys.find((k) => k.n === n)?.kid;
if (!kid) {
  throw new Error('Clé de test absente de Keycloak : relancer Keycloak avec le realm du dépôt');
}

const b64 = (objet) => Buffer.from(JSON.stringify(objet)).toString('base64url');
const entete = b64({ alg: 'RS256', typ: 'JWT', kid });
const maintenant = Math.floor(Date.now() / 1000);
const jetons = [];
for (let i = 0; i <= nombre; i++) { // un de plus : la « sonde » qui attend que la file connaisse la vente
  const contenu = b64({
    iss: emetteur,
    aud: 'ticketrush-api',
    sub: crypto.randomUUID(),
    iat: maintenant,
    exp: maintenant + 2 * 3600, // 2 h : le temps de préparer et de lancer le test
    realm_access: { roles: ['acheteur'] },
  });
  const signature = crypto.sign('sha256', Buffer.from(`${entete}.${contenu}`), cle).toString('base64url');
  jetons.push(`${entete}.${contenu}.${signature}`);
}
fs.writeFileSync(new URL('jetons.json', import.meta.url), JSON.stringify(jetons));
console.log(`${nombre} jetons d'acheteurs (+ 1 sonde) écrits dans load-tests/jetons.json`);
