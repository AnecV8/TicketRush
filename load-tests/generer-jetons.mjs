// Prépare le test de charge : 50 000 acheteurs demandent 50 000 comptes différents (un compte = une place, Q13).
// Les créer dans Keycloak prendrait trop de temps : on fabrique leurs jetons avec une clé RSA de test.
//
// 1. node generer-jetons.mjs preparer
//    Génère une clé neuve (jamais versionnée) et un realm « charge » = realm du dépôt + cette clé,
//    que docker-compose.charge.yml donne à Keycloak. Le realm normal ne fait donc jamais confiance à cette clé.
// 2. node generer-jetons.mjs [nombre]   (Keycloak lancé avec docker-compose.charge.yml, sur http://localhost:8180)
//    Écrit les jetons dans jetons.json.
import crypto from 'node:crypto';
import fs from 'node:fs';

const fichierCle = new URL('cle-charge.pem', import.meta.url);

if (process.argv[2] === 'preparer') {
  const { privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
  const pem = privateKey.export({ type: 'pkcs8', format: 'pem' });
  fs.writeFileSync(fichierCle, pem);

  const realm = JSON.parse(fs.readFileSync(new URL('../keycloak/ticketrush-realm.json', import.meta.url), 'utf8'));
  // Déclarer une clé remplace les clés par défaut : on redéclare celles que Keycloak génère lui-même.
  // La clé de test a une priorité plus faible : Keycloak continue de signer avec sa propre clé.
  realm.components = {
    'org.keycloak.keys.KeyProvider': [
      { name: 'rsa-generated', providerId: 'rsa-generated', subComponents: {}, config: { priority: ['100'] } },
      { name: 'hmac-generated-hs512', providerId: 'hmac-generated', subComponents: {}, config: { priority: ['100'], algorithm: ['HS512'] } },
      { name: 'aes-generated', providerId: 'aes-generated', subComponents: {}, config: { priority: ['100'] } },
      {
        name: 'cle-test-charge', providerId: 'rsa', subComponents: {},
        config: { priority: ['10'], enabled: ['true'], active: ['true'], algorithm: ['RS256'], privateKey: [pem] },
      },
    ],
  };
  fs.mkdirSync(new URL('keycloak-charge/', import.meta.url), { recursive: true });
  fs.writeFileSync(new URL('keycloak-charge/ticketrush-realm.json', import.meta.url), JSON.stringify(realm, null, 2));
  console.log('Clé de test et realm « charge » écrits (non versionnés). Lancer Keycloak avec docker-compose.charge.yml.');
  process.exit(0);
}

const nombre = Number(process.argv[2] ?? 50000);
const emetteur = 'http://localhost:8180/realms/ticketrush';
if (!fs.existsSync(fichierCle)) {
  throw new Error("Pas de clé de test : lancer d'abord « node generer-jetons.mjs preparer »");
}
const cle = crypto.createPrivateKey(fs.readFileSync(fichierCle));

// L'identifiant (kid) de la clé est celui que Keycloak lui a donné : on le retrouve dans ses clés publiques.
const n = crypto.createPublicKey(cle).export({ format: 'jwk' }).n;
const { keys } = await (await fetch(`${emetteur}/protocol/openid-connect/certs`)).json();
const kid = keys.find((k) => k.n === n)?.kid;
if (!kid) {
  throw new Error('Clé de test absente de Keycloak : le lancer avec docker-compose.charge.yml');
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
