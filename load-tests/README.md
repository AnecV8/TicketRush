# Tests de charge (k6)

## Q4 : pic d'arrivées dans la file d'attente

[`q4-pic-file-attente.js`](q4-pic-file-attente.js) simule 50 000 acheteurs qui entrent dans la file d'attente dans la minute qui suit l'ouverture d'une vente, à travers la passerelle. Un acheteur sur cinq recharge sa page. Mesure attendue ([section 10](../docs/arc42/10-qualite.md), Q4) : p95 de l'entrée < 2 s et moins de 1 % d'erreurs.

Avant le pic, le script programme une vente qui ouvre 40 s plus tard (compte `organisateur1`), puis attend que la file d'attente la connaisse.

### Des jetons pour 50 000 comptes différents

Un compte n'a qu'une place dans la file (Q13) : il faut 50 000 comptes. Les créer dans Keycloak et leur demander un jeton prendrait trop de temps. [`generer-jetons.mjs`](generer-jetons.mjs) fabrique donc les jetons lui-même, signés par une **clé de test** ([`cle-charge-test.pem`](cle-charge-test.pem)) importée dans le realm. Keycloak publie sa clé publique, et la passerelle et les services acceptent ces jetons comme les siens. Clé de test versionnée : dette D12.

### Lancer le test

```powershell
docker compose up -d --wait
node load-tests/generer-jetons.mjs 50000
docker run --rm --network ticketrush_default -v "${PWD}/load-tests:/scripts" -w /scripts `
  -e PASSERELLE=http://passerelle:8080 -e KEYCLOAK=http://keycloak:8080 `
  grafana/k6 run q4-pic-file-attente.js
```

k6 tourne dans le réseau Docker du projet : en passant par les ports publiés de Docker Desktop, des connexions étaient coupées (`EOF`) dès quelques centaines de requêtes par seconde. `-e ACHETEURS=8000` change le nombre d'arrivées par minute, et `-e FILE=http://file-attente:8080` vise la file d'attente sans la passerelle (pour trouver le goulot).

### Résultats (12/12/2026, un seul poste)

Poste Windows avec Docker Desktop (6 cœurs, 8 Go), partagé avec un autre projet ; services limités à 512 Mo (contrainte T2).

| Arrivées par minute                     | p95 de l'entrée | Erreurs | Remarque                                                                           |
|-----------------------------------------|-----------------|---------|------------------------------------------------------------------------------------|
| 3 000, passerelle avec threads virtuels | 4,7 s           | 0 %     | Passerelle lente, processeur presque au repos (ADR 0008)                           |
| 3 000, file d'attente seule             | 20 ms           | 0 %     | La file n'est pas le goulot                                                        |
| 3 000, passerelle sans threads virtuels | 33 ms           | 0 %     |                                                                                    |
| 8 000                                   | 117 ms          | 0 %     | ✅                                                                                  |
| 50 000                                  | 15,4 s          | 0 %     | ❌ Passerelle saturée (processeur, 512 Mo) : 13 540 acheteurs servis dans la minute |
