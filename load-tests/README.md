# Tests de charge (k6)

## Q4 : pic d'arrivées dans la file d'attente

[`q4-pic-file-attente.js`](q4-pic-file-attente.js) simule 50 000 acheteurs qui entrent dans la file d'attente dans la minute qui suit l'ouverture d'une vente, à travers la passerelle. Un acheteur sur cinq recharge sa page. Mesure attendue ([section 10](../docs/arc42/10-qualite.md), Q4) : p95 de l'entrée < 2 s et moins de 1 % d'erreurs.

Avant le pic, le script programme une vente qui ouvre 40 s plus tard (compte `organisateur1`), puis attend que la file d'attente la connaisse.

### Des jetons pour 50 000 comptes différents

Un compte n'a qu'une place dans la file (Q13) : il faut 50 000 comptes. Les créer dans Keycloak et leur demander un jeton prendrait trop de temps. [`generer-jetons.mjs`](generer-jetons.mjs) fabrique donc les jetons lui-même, signés par une **clé de test générée sur le poste** (jamais versionnée). Seul Keycloak lancé avec [`docker-compose.charge.yml`](../docker-compose.charge.yml) fait confiance à cette clé : le realm du dépôt ne la connaît pas, donc personne ne peut fabriquer de jeton accepté en dehors du test.

### Lancer le test

```powershell
node load-tests/generer-jetons.mjs preparer
docker compose -f docker-compose.yml -f docker-compose.charge.yml up -d --wait
node load-tests/generer-jetons.mjs 50000
docker run --rm --network ticketrush_default -v "${PWD}/load-tests:/scripts" -w /scripts `
  -e PASSERELLE=http://passerelle:8080 -e KEYCLOAK=http://keycloak:8080 `
  grafana/k6 run q4-pic-file-attente.js
```

k6 tourne dans le réseau Docker du projet : en passant par les ports publiés de Docker Desktop, des connexions étaient coupées (`EOF`) dès quelques centaines de requêtes par seconde. `-e ACHETEURS=8000` change le nombre d'arrivées par minute, et `-e FILE=http://file-attente:8080` vise la file d'attente sans la passerelle (pour trouver le goulot).

Après le test, `docker compose up -d --wait` relance Keycloak avec le realm normal, qui ne connaît plus la clé de test.

k6 **abandonne** les arrivées qu'il ne peut plus lancer faute d'acheteurs virtuels libres (`dropped_iterations`), sans les compter comme erreurs. Un seuil `dropped_iterations: count==0` fait donc échouer le test dans ce cas.

### Résultats (12/12/2026, un seul poste)

Poste Windows avec Docker Desktop (6 cœurs, 8 Go), partagé avec un autre projet ; services limités à 512 Mo (contrainte T2).

| Arrivées par minute                     | p95 de l'entrée | Erreurs | Remarque                                                                           |
|-----------------------------------------|-----------------|---------|------------------------------------------------------------------------------------|
| 3 000, passerelle avec threads virtuels | 4,7 s           | 0 %     | Passerelle lente, processeur presque au repos (ADR 0008)                           |
| 3 000, file d'attente seule             | 20 ms           | 0 %     | La file n'est pas le goulot                                                        |
| 3 000, passerelle sans threads virtuels | 33 ms           | 0 %     |                                                                                    |
| 8 000                                   | 117 ms          | 0 %     | ✅                                                                                  |
| 50 000                                  | 15,4 s          | 0 %     | ❌ Passerelle saturée : 13 540 servis, 36 461 arrivées abandonnées par k6 (73 %)    |

**Démarrage à froid :** juste après le démarrage des services, les JVM ne sont pas encore optimisées. Un premier essai à 6 000 par minute a donné un p95 de 16,9 s, contre 348 ms sur des services déjà chauds. Les mesures ci-dessus sont faites après un premier passage.

## Q12 : ordre d'admission

Après un test k6, le script `verifier-q12.mjs` lit les événements de la file d'attente et vérifie, pour chaque vente :

1. que le rang suit l'heure d'arrivée (les acheteurs de la salle d'attente, tirés au sort, sont exclus) ;
2. que les acheteurs sont admis dans l'ordre de leur rang, et une seule fois.

Une fois toutes les files vides :

```bash
docker exec ticketrush-redpanda-1 rpk topic consume file-attente.evenements -o :end -f '%v\n' | node verifier-q12.mjs
```

**Résultat (12/12/2026)** : 6 000 arrivées en une minute, services démarrés à froid, **0 inversion** et aucune double admission. ✅

Le premier essai avait échoué (358 comptes admis deux fois) : un tour d'admission durait plus que son verrou, et deux tours se chevauchaient. Le verrou est maintenant tenu pendant tout le tour (ADR 0010).

## Q13 : robots

[`q13-robots.js`](q13-robots.js) joue un robot avec le compte `acheteur1` :

1. il ouvre 1 000 sessions (100 en même temps) dans la salle d'attente d'une vente : chacune doit être ramenée à la position existante ;
2. il essaie de réserver avec des jetons d'admission invalides, fabriqués par [`generer-jetons-robot.mjs`](generer-jetons-robot.mjs) avec la clé de test de la file d'attente (dette D16) : jeton absent, illisible, falsifié, d'un autre émetteur, expiré ou d'un autre compte. Chacun doit être refusé (403).

Pas besoin de `docker-compose.charge.yml` : le robot utilise un vrai compte Keycloak.

```powershell
docker compose up -d --wait
node load-tests/generer-jetons-robot.mjs
docker run --rm --network ticketrush_default -v "${PWD}/load-tests:/scripts" -w /scripts `
  -e PASSERELLE=http://passerelle:8080 -e KEYCLOAK=http://keycloak:8080 `
  grafana/k6 run q13-robots.js
docker exec ticketrush-redpanda-1 rpk topic consume file-attente.evenements -o :end -f '%v\n' | node load-tests/verifier-q13.mjs
```

[`verifier-q13.mjs`](verifier-q13.mjs) vérifie sur les événements de la file que chaque compte n'a qu'une entrée et au plus une admission par vente.

**Résultat (12/12/2026)** : 1 001 sessions ramenées à 1 position (1 000 entrées en double), et 1 200 jetons d'admission invalides refusés sur 1 200, chacun journalisé par la passerelle avec son motif. ✅
