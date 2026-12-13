// Vérifie Q13 sur les événements de la file d'attente : quel que soit le nombre de sessions,
// chaque compte n'a qu'une entrée et au plus une admission par vente.
// Usage : rpk topic consume file-attente.evenements ... | node verifier-q13.mjs
import readline from 'node:readline';

const ventes = new Map(); // vente -> { entrees: Map<compte, n>, admis: Map<compte, n>, doublons }
for await (const ligne of readline.createInterface({ input: process.stdin })) {
  if (!ligne.trim()) continue;
  const { type, data } = JSON.parse(ligne);
  if (!ventes.has(data.spectacleId)) ventes.set(data.spectacleId, { entrees: new Map(), admis: new Map(), doublons: 0 });
  const v = ventes.get(data.spectacleId);
  if (type === 'AcheteurEntreDansLaFile') v.entrees.set(data.compteId, (v.entrees.get(data.compteId) ?? 0) + 1);
  if (type === 'AcheteurAdmis') v.admis.set(data.compteId, (v.admis.get(data.compteId) ?? 0) + 1);
  if (type === 'EntreeEnDoubleRamenee') v.doublons++;
}

let echec = false;
for (const [vente, v] of ventes) {
  const entreesMultiples = [...v.entrees.values()].filter((n) => n > 1).length;
  const admisMultiples = [...v.admis.values()].filter((n) => n > 1).length;
  console.log(`Vente ${vente} : ${v.entrees.size} compte(s) en file, ${v.doublons} entrée(s) en double ramenée(s), ` +
    `${entreesMultiples} compte(s) entrés plusieurs fois, ${admisMultiples} compte(s) admis plusieurs fois`);
  if (entreesMultiples + admisMultiples > 0) echec = true;
}
console.log(echec ? 'Q13 : ÉCHEC' : 'Q13 : OK, une seule position par compte');
process.exit(echec ? 1 : 0);
