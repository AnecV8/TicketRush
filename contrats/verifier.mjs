// Fonction de fitness : compatibilité des contrats d'événements.
// Règles : docs/arc42/08-concepts-transverses.md, parties « Enveloppe » et « Évolution des schémas ».
// Usage, depuis contrats/ : node verifier.mjs [référence git de base, par exemple origin/main]
import { readdirSync, readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import Ajv2020 from 'ajv/dist/2020.js';
import addFormats from 'ajv-formats';

const DOSSIER = fileURLToPath(new URL('.', import.meta.url));
const SCHEMA = /^([a-z][a-z0-9-]*)\/([A-Z][A-Za-z]*)\.v([1-9][0-9]*)\.schema\.json$/;
const EXEMPLE = /^([a-z][a-z0-9-]*)\/exemples\/([A-Z][A-Za-z]*)\.v([1-9][0-9]*)\.json$/;
const ENVELOPPE = 'enveloppe.schema.json';

let erreurs = 0;
function erreur(fichier, message) {
    erreurs++;
    console.log(process.env.GITHUB_ACTIONS
        ? `::error file=contrats/${fichier}::${message}`
        : `ERREUR contrats/${fichier} : ${message}`);
}

// Fichiers .json sous contrats/, chemins avec « / », sans node_modules.
function lister(dossier = '') {
    return readdirSync(join(DOSSIER, dossier), { withFileTypes: true }).flatMap((entree) => {
        const chemin = dossier ? `${dossier}/${entree.name}` : entree.name;
        if (entree.isDirectory()) return entree.name === 'node_modules' ? [] : lister(chemin);
        return chemin.endsWith('.json') ? [chemin] : [];
    });
}
const lire = (fichier) => JSON.parse(readFileSync(join(DOSSIER, fichier), 'utf8'));
const texte = (erreursAjv) => erreursAjv
    .map((e) => `${e.instancePath || '/'} ${e.message}${e.params.additionalProperty ? ` (${e.params.additionalProperty})` : ''}`)
    .join(' ; ');

// 1. Les schémas se compilent et les exemples les respectent.
const ajv = new Ajv2020({ allErrors: true });
addFormats(ajv);
const validerEnveloppe = ajv.compile(lire(ENVELOPPE));
const schemas = new Map();
const exemples = [];

for (const fichier of lister()) {
    if (fichier === ENVELOPPE || !fichier.includes('/')) continue;
    if (SCHEMA.test(fichier)) {
        try {
            schemas.set(fichier, ajv.compile(lire(fichier)));
        } catch (e) {
            erreur(fichier, `schéma invalide : ${e.message}`);
        }
    } else if (EXEMPLE.test(fichier)) {
        exemples.push(fichier);
    } else {
        erreur(fichier, 'nom non conforme : <contexte>/<Type>.v<N>.schema.json ou <contexte>/exemples/<Type>.v<N>.json');
    }
}

for (const fichier of exemples) {
    const [, contexte, type, version] = fichier.match(EXEMPLE);
    const schema = `${contexte}/${type}.v${version}.schema.json`;
    const evenement = lire(fichier);
    if (!validerEnveloppe(evenement)) {
        erreur(fichier, `enveloppe invalide : ${texte(validerEnveloppe.errors)}`);
        continue;
    }
    if (evenement.type !== type || evenement.version !== Number(version) || evenement.source !== contexte) {
        erreur(fichier, `type, version ou source ne correspondent pas au nom du fichier (${contexte}, ${type}, v${version})`);
    }
    const validerData = schemas.get(schema);
    if (!validerData) erreur(fichier, `aucun schéma ${schema}`);
    else if (!validerData(evenement.data)) erreur(fichier, `data invalide : ${texte(validerData.errors)}`);
}

for (const schema of schemas.keys()) {
    const [, contexte, type, version] = schema.match(SCHEMA);
    if (!exemples.includes(`${contexte}/exemples/${type}.v${version}.json`)) {
        erreur(schema, `aucun exemple ${contexte}/exemples/${type}.v${version}.json`);
    }
}

// 2. Chaque schéma déjà présent sur la branche de base n'évolue que par ajout de champs optionnels.
function comparer(fichier, ancien, nouveau, chemin = '') {
    const ici = chemin || 'racine';
    for (const mot of ['type', 'format', 'enum', 'const']) {
        if (JSON.stringify(ancien[mot]) !== JSON.stringify(nouveau[mot])) {
            erreur(fichier, `${ici} : « ${mot} » modifié (${JSON.stringify(ancien[mot])} → ${JSON.stringify(nouveau[mot])})`);
        }
    }
    const requisAvant = ancien.required ?? [];
    const requisApres = nouveau.required ?? [];
    for (const champ of requisApres.filter((c) => !requisAvant.includes(c))) {
        erreur(fichier, `${chemin ? `${chemin}.` : ''}${champ} : nouveau champ obligatoire`);
    }
    for (const [champ, sousSchema] of Object.entries(ancien.properties ?? {})) {
        const nom = chemin ? `${chemin}.${champ}` : champ;
        const suivant = nouveau.properties?.[champ];
        if (!suivant) erreur(fichier, `${nom} : champ supprimé ou renommé`);
        else {
            if (requisAvant.includes(champ) && !requisApres.includes(champ)) {
                erreur(fichier, `${nom} : champ obligatoire devenu optionnel`);
            }
            comparer(fichier, sousSchema, suivant, nom);
        }
    }
    if (ancien.items && nouveau.items) comparer(fichier, ancien.items, nouveau.items, `${ici}[]`);
}

const base = process.argv[2];
if (base) {
    const git = (...args) => execFileSync('git', args, { cwd: DOSSIER, encoding: 'utf8' });
    const fichiersBase = git('ls-tree', '-r', '--name-only', base, '--', '.')
        .split('\n')
        .filter((f) => f === ENVELOPPE || SCHEMA.test(f));
    for (const fichier of fichiersBase) {
        if (!existsSync(join(DOSSIER, fichier))) {
            console.log(`ATTENTION contrats/${fichier} supprimé : vérifier qu'aucun consommateur ne l'utilise encore`);
            continue;
        }
        const avant = erreurs;
        comparer(fichier, JSON.parse(git('show', `${base}:./${fichier}`)), lire(fichier));
        if (erreurs > avant && fichier !== ENVELOPPE) {
            const [, contexte, type, version] = fichier.match(SCHEMA);
            console.log(`  → changement incompatible : créer ${contexte}/${type}.v${Number(version) + 1}.schema.json au lieu de modifier la v${version}`);
        }
    }
    console.log(`${fichiersBase.length} schéma(s) comparé(s) avec ${base}`);
}

console.log(`${schemas.size} schéma(s) de data, ${exemples.length} exemple(s) vérifié(s)`);
if (erreurs > 0) {
    console.log(`${erreurs} erreur(s) : contrat incompatible ou invalide`);
    process.exit(1);
}
console.log('Contrats compatibles');