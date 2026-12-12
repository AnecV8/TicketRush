// Scénario Q12 : les acheteurs sont admis dans l'ordre d'arrivée, 0 inversion.
// Lit les événements de la file (un par ligne, JSON) sur l'entrée standard, après un test k6 :
//
//   docker exec ticketrush-redpanda-1 rpk topic consume file-attente.evenements -o :end -f '%v\n' | node load-tests/verifier-q12.mjs
//
// Pour chaque vente, deux vérifications :
// 1. Arrivée → rang : deux entrées à plus de 100 ms d'écart ont leurs rangs dans le même ordre.
// 2. Rang → admission : les AcheteurAdmis d'une vente (même clé, donc même partition, dans l'ordre) ont des rangs croissants.
import readline from 'node:readline';

const ventes = new Map();
const vente = (id) => ventes.get(id) ?? ventes.set(id, { entrees: [], admis: [] }).get(id);

for await (const ligne of readline.createInterface({ input: process.stdin })) {
  if (!ligne.trim().startsWith('{')) continue;
  const evenement = JSON.parse(ligne);
  const { spectacleId, rang } = evenement.data;
  if (evenement.type === 'AcheteurEntreDansLaFile' && !evenement.data.salleAttente) {
    vente(spectacleId).entrees.push({ rang, temps: Date.parse(evenement.time) });
  } else if (evenement.type === 'AcheteurAdmis') {
    vente(spectacleId).admis.push(rang);
  }
}

let echec = false;
for (const [id, { entrees, admis }] of ventes) {
  // 1. Triées par rang, les heures d'arrivée ne doivent jamais reculer de plus de 100 ms.
  entrees.sort((a, b) => a.rang - b.rang);
  let plusTard = -Infinity;
  let inversionsArrivee = 0;
  for (const { temps } of entrees) {
    if (temps + 100 < plusTard) inversionsArrivee++;
    plusTard = Math.max(plusTard, temps);
  }
  // 2. Dans l'ordre des admissions, le rang doit toujours augmenter.
  let inversionsAdmission = 0;
  for (let i = 1; i < admis.length; i++) {
    if (admis[i] < admis[i - 1]) inversionsAdmission++;
  }
  console.log(`Vente ${id} : ${entrees.length} entrées après l'ouverture, ${admis.length} admissions, `
    + `${inversionsArrivee} inversion(s) arrivée → rang, ${inversionsAdmission} inversion(s) rang → admission`);
  if (inversionsArrivee + inversionsAdmission > 0) echec = true;
}
if (ventes.size === 0) {
  console.log('Aucun événement lu : la file a-t-elle publié sur file-attente.evenements ?');
  echec = true;
}
console.log(echec ? 'Q12 : ÉCHEC' : 'Q12 : OK, 0 inversion');
process.exit(echec ? 1 : 0);
