# Tests de charge (k6)

## Q1 et Q2 : zéro survente au pic de la vente

[`q1-zero-survente.js`](q1-zero-survente.js) simule 50 000 acheteurs qui tentent d'acheter 5 000 places : chacun en choisit 1 ou 2 au hasard parmi toutes, donc beaucoup se disputent les mêmes. S'il les obtient (201), il paie ; sinon (409), il abandonne. Mesures attendues ([section 10](../docs/arc42/10-qualite.md)) : p95 de la réservation < 1 s (Q2), puis, en base, 0 place vendue deux fois et billets ≤ 5 000 (Q1).

La file d'attente est contournée exprès : [`preparer-q1.mjs`](preparer-q1.mjs) fabrique un jeton d'admission par acheteur avec la clé de test de la file (dette D16). Q1 mesure la réservation sous la pire charge, pas le débit d'admission (ADR 0010).

```powershell
node load-tests/generer-jetons.mjs preparer
docker compose -f docker-compose.yml -f docker-compose.charge.yml up -d --build --wait
node load-tests/generer-jetons.mjs 50000
node load-tests/preparer-q1.mjs
docker run --rm --network ticketrush_default -v "${PWD}/load-tests:/scripts" -w /scripts `
  -e CIBLE=http://passerelle:8080 grafana/k6 run q1-zero-survente.js
Get-Content load-tests/verifier-q1.sql | docker exec -i ticketrush-postgres-1 psql -U ticketrush -d ticketrush
```

`-e PAR_SECONDE=200` change le débit (50 tentatives par seconde par défaut, le débit d'admission de la file, [ADR 0010](../docs/adr/0010-file-attente.md) ; au-delà, on mesure un pic que la file empêche), `-e CIBLE=http://reservation:8080` vise la réservation sans la passerelle (la passerelle sature vers 8 000 arrivées par minute, voir Q4). La dernière ligne de [`verifier-q1.sql`](verifier-q1.sql) affiche `ZERO SURVENTE : OK` ou `SURVENTE DETECTEE : ECHEC`.

### Essai rapide d'une vente, à la main

[`essai-vente.mjs`](essai-vente.mjs) programme une vente de 10 places, réserve 2 places avec `acheteur1`, paie, puis vérifie qu'une place vendue est refusée (409) et qu'une réservation sans jeton d'admission l'est aussi (403). Pile lancée normalement (`docker compose up -d --build --wait`), puis `node load-tests/essai-vente.mjs`.

### Preuve SQL, sans Java ni Docker

[`preuve-sql-survente.py`](preuve-sql-survente.py) rejoue directement les requêtes de `StockJdbc` sur un PostgreSQL 16, avec des connexions concurrentes : blocage, paiement accepté (vente et billet) ou refusé (libération).

**Résultat (14/12/2026, PostgreSQL 16 local)** :

| Acheteurs | Places | Connexions | Places vendues | Vendues deux fois | Interblocages |
|-----------|--------|------------|----------------|-------------------|---------------|
| 3 000     | 50     | 100        | 50 (épuisé, `StockEpuise` marqué 1 fois) | 0 | 0 |
| 5 000     | 500    | 64         | 482            | 0                 | 0             |
| 50 000    | 5 000  | 120        | 4 821          | 0                 | 0             |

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

## Q14 en CI : fonction de fitness de performance

[`q14-catalogue-ci.js`](q14-catalogue-ci.js) est lancé par le job CI « Performance (Q14, catalogue) » à chaque pull request. Il programme un spectacle (compte `organisateur1`), puis lit sa fiche à travers la passerelle, sans jeton : la lecture du catalogue est publique. Une lecture sur cinq affiche aussi la liste des spectacles à venir.

- **Charge légère** : 20 lectures par seconde pendant 20 s pour chauffer les JVM, sans mesure, puis 50 par seconde pendant 1 min. Sur le runner, k6 partage les processeurs avec la passerelle, le catalogue, PostgreSQL, Redis, Redpanda, Keycloak et l'observabilité : on ne cherche pas le pic.
- **Seuils**, sur la minute mesurée : p95 < 300 ms (la mesure de Q14), moins de 1 % d'erreurs, plus de 99 % de réponses correctes, aucune lecture abandonnée par k6. Un seuil franchi donne le code de sortie 99, qui fait échouer le job.
- **Ce que le job prouve** : qu'une modification n'a pas rendu la lecture du catalogue beaucoup plus lente ou fragile (régression). Il ne prouve pas que Q14 tient au pic, qui reste le rôle d'un test de charge sur un poste ([section 10](../docs/arc42/10-qualite.md#fonctions-de-fitness)).

Lancer le même test sur le poste :

```powershell
docker compose up -d --wait passerelle catalogue
docker run --rm --network ticketrush_default -v "${PWD}/load-tests:/scripts:ro" -w /scripts `
  -e PASSERELLE=http://passerelle:8080 -e KEYCLOAK=http://keycloak:8080 `
  grafana/k6:2.4.0 run q14-catalogue-ci.js
```

`-e SEUIL_P95=5` rend le seuil volontairement trop strict, pour vérifier que le test échoue.

### Résultats (13/12/2026, essai local limité à 2 processeurs)

Toute la pile et k6 limités aux mêmes 2 processeurs (`cpuset`), pour s'approcher d'un runner.

| Essai                                                                                     | p95 mesuré | Résultat                                                      |
|-------------------------------------------------------------------------------------------|------------|---------------------------------------------------------------|
| Services démarrés à froid                                                                 | 23,7 ms    | ✅ Passe                                                       |
| Seuil volontairement trop strict (`SEUIL_P95=5`)                                          | 12,9 ms    | ❌ Échoue (code 99)                                            |
| Redis arrêté : le catalogue attend Redis (200 ms au plus), puis lit PostgreSQL            | 447 ms     | ❌ Échoue : p95, et 22 lectures abandonnées par k6             |
| Passerelle avec threads virtuels ([ADR 0008](../docs/adr/0008-technologie-passerelle.md)) | 13,5 ms    | ✅ Passe : ce ralentissement n'apparaît qu'à forte concurrence |

Pendant l'échauffement, la lecture la plus lente a pris 3,7 s : sans échauffement, un démarrage à froid suffirait à faire échouer le job.
