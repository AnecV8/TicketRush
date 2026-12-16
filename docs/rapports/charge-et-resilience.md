# Rapport des tests de charge et de résilience

Ce rapport rassemble les mesures des scénarios de qualité de la [section 10](../arc42/10-qualite.md) : ce qui a été mesuré, comment, avec quel résultat, et les défauts que ces tests ont fait trouver. Chaque résultat renvoie à sa source, où la méthode est détaillée.

**État au 15/12/2026** : la preuve de cohérence demandée par le sujet (50 000 acheteurs sur 5 000 places, aucune survente) est faite de bout en bout, avec la latence de réservation (Q2), la panne du prestataire de paiement (Q3), l'arrêt d'une instance de réservation (Q7) et la fraîcheur de l'analytique (Q6). Seul Q4 n'est pas tenu, sur un seul poste.

## Environnement de mesure

| Élément       | Valeur                                                                                                                                                                                                                         |
|---------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Poste         | Deux postes Windows différents, avec Docker Desktop et 8 Go de mémoire : celui de Basma (6 cœurs, partagé avec un autre projet) pour la première mesure de Q4 (12/12), celui de Mariam (8 processeurs) pour la seconde (14/12) et pour Q1, Q2, Q3, Q6 et Q7 (14 et 15/12) |
| Pile          | Toute la pile de `docker-compose.yml` sur le poste de mesure ; chaque service Java limité à 512 Mo (contrainte T2, ADR 0003)                                                                                                   |
| Générateur    | k6, lancé dans le réseau Docker du projet ([`load-tests/`](../../load-tests/README.md))                                                                                                                                        |
| Observation   | Métriques, traces et journaux dans Grafana (ADR 0002), alertes de la [section 8](../arc42/08-concepts-transverses.md#alertes)                                                                                                  |
| Limite connue | k6 et toute la pile se partagent le même processeur : un seuil manqué mesure aussi le poste (risque R1, [section 11](../arc42/11-risques-dette.md))                                                                            |

## Synthèse

| Scénario | Type       | Mesure attendue                                                       | Résultat                                                               | État |
|----------|------------|-----------------------------------------------------------------------|------------------------------------------------------------------------|------|
| Q4       | Charge     | 50 000 arrivées en 1 min : p95 < 2 s, < 1 % d'erreurs                 | 40 013 servies sur 50 000, p95 de 3,91 s, 0 % d'erreur (14/12)         | ❌    |
| Q6       | Charge     | Vente affichée en moins de 5 s (p95)                                  | p95 de 1,5 s de la vente au flux SSE, avec un relais à 200 (15/12)     | ✅    |
| Q12      | Charge     | 0 inversion entre arrivée et admission                                | 0 inversion sur 6 000 arrivées en 1 min                                | ✅    |
| Q13      | Sécurité   | 1 000 sessions ramenées à 1 ; 100 % des jetons invalides refusés      | 1 001 sessions ramenées à 1 ; 1 200 jetons refusés sur 1 200           | ✅    |
| Q14      | Charge     | Lecture du catalogue : p95 < 300 ms                                   | Vérifié en CI à 50 lectures par seconde (régression seulement)         | ✅    |
| Q8       | Résilience | Service en cause nommé en moins de 1 min                              | Catalogue tué : nommé à 43 s ; PostgreSQL, Redis, Redpanda : 31 à 46 s | ✅    |
| Q9       | Résilience | Retard rattrapé, compteurs exacts, aucun doublon                      | Retard de 2 400 messages revenu à 0 en moins de 1 min, agrégats exacts | ✅    |
| Q1       | Cohérence  | 0 place vendue deux fois, 50 000 acheteurs, 5 000 places              | 4 990 places vendues, 4 990 billets, 0 survente (15/12)                | ✅    |
| Q2       | Charge     | Réservation : p95 < 1 s                                               | p95 de 21,6 ms à 50 demandes/s, 0 erreur serveur (15/12)               | ✅    |
| Q3       | Résilience | Prestataire de paiement en panne : 0 place perdue ni vendue deux fois | Arrêt de 62 s : 0 place perdue, 0 survente, ventes reprises (15/12)    | ✅    |
| Q7       | Résilience | Instance de réservation arrêtée : reprise en moins de 30 s            | Reprise en 3 s, aucune vente confirmée perdue (15/12)                  | ✅    |

## Tests de charge

### Q1 et Q2 : zéro survente et latence de réservation

[`q1-zero-survente.js`](../../load-tests/q1-zero-survente.js) simule 50 000 acheteurs, chacun avec son compte et son jeton d'admission, sur une vente neuve de 5 000 places, à travers la passerelle. Chacun demande 1 ou 2 places au hasard : beaucoup veulent les mêmes. S'il les obtient, il paie ; sinon, il abandonne ou, une fois sur dix, réessaie avec une autre place. Les demandes arrivent à 50 par seconde, le débit d'admission de la file ([ADR 0010](../adr/0010-file-attente.md)), pendant 17 min.

| Mesure (15/12)                                  | Attendu                   | Résultat                                  |
|-------------------------------------------------|---------------------------|-------------------------------------------|
| Places vendues deux fois                        | 0                         | 0 ✅                                       |
| Billets émis                                    | Au plus 5 000             | 4 990, pour 4 990 places vendues ✅        |
| p95 de la réservation                           | < 1 s                     | 21,6 ms (p99 de 450 ms, maximum 4,06 s) ✅ |
| Erreurs serveur sur la réservation              | < 1 %                     | 0 ✅                                       |
| Acheteurs non servis (`dropped_iterations`)     | 0                         | 0 ✅                                       |
| Paiements avec une réponse inattendue           | 0                         | 0 ✅                                       |

Le contrôle en base est fait par [`verifier-q1.sql`](../../load-tests/verifier-q1.sql) : 3 951 réservations confirmées, 425 annulées (paiement refusé, 10 % simulés).

**Au-delà du débit d'admission**, avec des essais plus courts (14/12) :

| Demandes par seconde | Prévues | Terminées | p95 de la réservation | Services arrêtés          | Survente |
|----------------------|---------|-----------|-----------------------|---------------------------|----------|
| 50                   | 6 000   | 6 001     | 51,6 ms               | Aucun                     | 0        |
| 200                  | 24 000  | 10 780    | 29,96 s               | Passerelle                | 0        |
| 500                  | 50 000  | 13 384    | 18,36 s               | Passerelle et réservation | 0        |

- **Lecture** : le zéro survente tient même quand la pile sature et que des services s'arrêtent ; la latence, elle, ne tient que si la file limite le débit. C'est son rôle.
- La plupart des réponses sont des refus rapides (409, place déjà prise), qui font baisser le p95. Les réservations réussies seules ont un p95 de 28,3 ms (mesuré pendant l'essai de Q3).
- À 50 demandes par seconde, la réservation monte à 499 Mo sur 512 (506 Mo pendant l'essai de Q3) : aucune marge pour augmenter le débit d'admission sans plus de mémoire ou d'instances.
- **Limite** : les 50 000 acheteurs n'arrivent pas à la même seconde, puisque la file les admet à 50 par seconde. La concurrence directe sur les mêmes places est couverte par la preuve SQL ([ADR 0013](../adr/0013-coherence-stock.md)).

### Q4 : pic d'arrivées dans la file d'attente

50 000 acheteurs virtuels entrent dans la file d'attente dans la minute qui suit l'ouverture, à travers la passerelle ; un sur cinq recharge sa page. Chaque acheteur a son propre compte : les jetons sont fabriqués par [`generer-jetons.mjs`](../../load-tests/generer-jetons.mjs) avec une clé de test que seul le realm de charge accepte.

| Date  | Poste                       | Arrivées par minute | Servies          | p95 de l'entrée | Erreurs | Résultat |
|-------|-----------------------------|---------------------|------------------|-----------------|---------|----------|
| 12/12 | 6 cœurs, partagé            | 8 000               | 8 000            | 117 ms          | 0 %     | ✅        |
| 12/12 | 6 cœurs, partagé            | 50 000              | 13 540 (27 %)    | 15,4 s          | 0 %     | ❌        |
| 14/12 | 8 processeurs, services chauds | 8 000            | 8 000            | 151 ms          | 0 %     | ✅        |
| 14/12 | 8 processeurs, services chauds | 50 000           | 40 013 (80 %)    | 3,91 s          | 0 %     | ❌        |

- k6 abandonne les arrivées qu'il ne peut plus lancer faute d'acheteurs virtuels libres (36 461 le 12/12, 9 989 le 14/12) : ce sont des acheteurs qui n'ont pas été servis, et le seuil `dropped_iterations` les compte comme un échec.
- Aucune erreur, aucun service redémarré, dans les deux mesures.
- La file d'attente seule tient 3 000 arrivées par minute avec un p95 de 20 ms : le goulot est la passerelle ([ADR 0008](../adr/0008-technologie-passerelle.md)).
- À la fin du test du 14/12, la file d'attente utilisait 499 Mo sur 512 et la passerelle 486 Mo sur 512 : la limite de mémoire est la prochaine piste.
- **Lecture** : avec presque le même code, le résultat suit la puissance du poste (risque R1). La file ne garde pas d'état dans le service (il est dans Redis) : on monte en charge en ajoutant des instances, ce qu'un seul poste ne permet pas de montrer.

### Q6 : fraîcheur de l'analytique

**De bout en bout (15/12).** Même vente que pour Q1, à 50 demandes par seconde, sur des services déjà chauds. Pendant la vente, un client lit le flux SSE du tableau de bord à travers l'application web et la passerelle, avec un compte organisateur. Pour chaque place vendue, on mesure le délai entre l'émission du billet en base et le premier message SSE qui la compte.

| Lots du relais | Vente | Acheteurs | Places vendues | Comptées par l'analytique | Délai médian | Délai p95 | Maximum |
|----------------|-------|-----------|----------------|---------------------------|--------------|-----------|---------|
| 20 (avant)     | A     | 18 000    | 4 653          | 4 653                     | 3,42 s       | 6,73 s ❌  | 9,89 s  |
| 20 (avant)     | B     | 18 000    | 4 662          | 4 662                     | 3,26 s       | 13,74 s ❌ | 14,54 s |
| 200 (après)    | C     | 9 000     | 4 004          | 4 004                     | 0,92 s       | 1,48 s ✅  | 1,82 s  |
| 200 (après)    | D     | 9 000     | 4 024          | 4 024                     | 0,91 s       | 1,46 s ✅  | 1,91 s  |
| 20 (contrôle)  | E     | 9 000     | 4 017          | 4 017                     | 11,02 s      | 16,31 s ❌ | 17,26 s |

- **Cause** : le relais de la boîte d'envoi ([ADR 0014](../adr/0014-saga-paiement.md)) publiait au plus 20 ventes par passage, puis attendait 500 ms, soit 22 à 30 ventes par seconde. Au début de la vente, environ 42 réservations sont confirmées par seconde : le retard s'accumule, puis se résorbe quand les ventes ralentissent.
- **Correction** : des lots de 200 dans le relais de la réservation. La vente E, refaite avec des lots de 20, confirme que le réglage est bien la cause.
- **Aucune vente perdue** : toutes les places vendues finissent sur le tableau de bord, même avec l'ancien réglage.
- **Limites** : l'affichage dans le navigateur n'est pas mesuré. Dans les ventes A et B, la réservation était aussi plus lente que pour Q1 (p95 de 2,37 et 3,65 s, quelques erreurs 502), sans cause établie ; dans la vente E, son p95 était de 278 ms.

**Analytique seule (13/12).** La réservation n'existait pas encore : 12 000 `VenteConfirmee` publiées en une minute (environ 200 par seconde) avec `rpk topic produce`, au format du contrat. p95 de 0,85 s, p99 de 0,97 s, sans le relais ni l'envoi SSE : cette mesure ne pouvait pas montrer le défaut du relais. Source : [section 10, Q6](../arc42/10-qualite.md#q6--fraîcheur-de-lanalytique).

### Q12 : équité de l'admission

6 000 arrivées en une minute, services démarrés à froid. [`verifier-q12.mjs`](../../load-tests/verifier-q12.mjs) relit les événements de la file : **0 inversion** entre l'heure d'arrivée et le rang, **0 inversion** entre le rang et l'ordre d'admission, aucun acheteur admis deux fois. ✅

### Q13 : robots et rejeu de jetons

[`q13-robots.js`](../../load-tests/q13-robots.js) ouvre 1 001 sessions avec le même compte : ramenées à **1 position** (1 000 entrées en double). Puis 1 200 tentatives de réservation avec un jeton d'admission absent, illisible, falsifié, d'un autre émetteur, expiré ou d'un autre compte : **1 200 refusées**, chacune journalisée avec son motif. ✅

### Q14 : lecture du catalogue (fonction de fitness)

À chaque pull request, le job CI « Performance (Q14, catalogue) » lit la fiche d'un spectacle à 50 lectures par seconde pendant 1 min, à travers la passerelle, et échoue si le p95 atteint 300 ms. Essai local limité à 2 processeurs (13/12) : p95 de 23,7 ms ; avec Redis arrêté, 447 ms et 22 lectures abandonnées, et le job échoue comme prévu.

Ce test détecte une régression ; il ne prouve pas que Q14 tient au pic de 50 000 visiteurs. Source : [`load-tests/`](../../load-tests/README.md#q14-en-ci--fonction-de-fitness-de-performance).

## Tests de résilience

Les pannes sont injectées à la main sur une copie de la pile : `docker kill` pour un arrêt brutal, `docker compose stop` pour un arrêt propre.

### Q3 : prestataire de paiement arrêté pendant la vente

Même test que Q1, avec une vente neuve et 30 000 acheteurs (15/12). `paiement-simule` est arrêté environ 40 s après le début, pendant 62 s, alors que les places se vendent le plus vite.

| Moment           | Ce qui se passe                                                                                                                      |
|------------------|--------------------------------------------------------------------------------------------------------------------------------------|
| Pendant la panne | On peut toujours réserver (p95 de 21,1 ms sur tout l'essai) ; 1 189 paiements reçoivent 503 (p95 de 28,8 ms) au lieu d'attendre      |
| Au redémarrage   | Les paiements reprennent : la dernière réservation touchée a été créée 3 s après                                                     |
| 5 min plus tard  | Les 1 189 réservations non payées expirent : leurs 1 541 places sont remises en vente, 1 235 sont revendues, 306 sont encore libres  |
| À la fin         | 4 635 places vendues pour 4 635 billets, 0 vendue deux fois, 0 restée bloquée, aucun événement en attente dans la boîte d'envoi ✅    |

- Le disjoncteur ([ADR 0014](../adr/0014-saga-paiement.md)) évite d'appeler un prestataire arrêté : 23 appels en échec seulement pour 1 189 paiements.
- **Limite** : dans le test, un acheteur qui reçoit 503 ne réessaie pas. Un vrai acheteur peut réessayer pendant 5 min sans perdre ses places.
- Alerte « Prestataire de paiement muet » ([PR #76](https://github.com/AnecV8/TicketRush/pull/76)), mesurée à part : courriel 37 s après l'arrêt.

### Q7 : une instance de réservation arrêtée pendant la vente

Deux instances derrière la passerelle (`docker compose up -d --wait --scale reservation=2`), même vente que pour Q1 à 50 demandes par seconde (15/12). Environ 35 s après le début, l'instance qui reçoit le plus de trafic est tuée (`docker kill`) et n'est pas relancée.

| Passerelle                                | Ventes | Réservation de nouveau possible | Réservations refusées (502) | Arrêt au pire moment (trafic léger) |
|-------------------------------------------|--------|---------------------------------|-----------------------------|-------------------------------------|
| Avant : adresse gardée 30 s               | 4      | Après 6 à 24 s                  | 292 à 1 166                 | 28,4 à 28,9 s (3 essais)            |
| Après correction : adresse gardée 5 s     | 2      | Après 3 s                       | 165 et 173                  | 3,5 à 4,2 s (5 essais) ✅            |

- **Cause** : les deux instances ont la même adresse, `reservation`. Java garde 30 s l'instance trouvée : la passerelle continuait d'appeler l'instance arrêtée alors que l'autre fonctionnait. La durée dépendait du moment de l'arrêt, et le pire cas touchait la limite de 30 s.
- **Correction** : `-Dsun.net.inetaddr.ttl=5` dans le [`Dockerfile` de la passerelle](../../src/passerelle/Dockerfile). Le p95 de la réservation avant l'arrêt ne change pas (36 et 38 ms avec 5 s, 33 à 101 ms avec 30 s, services déjà chauds).
- **Aucune réservation confirmée perdue** : chaque paiement accepté par le service se retrouve confirmé en base, et 0 place est vendue deux fois.
- **Paiements coupés par l'arrêt** : ils restent en `PAIEMENT_EN_COURS`, puis l'autre instance les fait expirer et remet leurs places en vente ([ADR 0014](../adr/0014-saga-paiement.md)). Si l'arrêt tombe juste après le débit, l'acheteur a payé sans recevoir de billet : le remboursement n'est pas fait (dette D18, [section 11](../arc42/11-risques-dette.md)).
- **Limites** : la passerelle ne réessaie pas, donc un acheteur reçoit une erreur 502 pendant ces quelques secondes et doit recommencer. Elle ne répartit pas non plus le trafic : une instance en reçoit presque tout à la fois. La seconde sert de secours, elle ne double pas la capacité.
- **Démarrage à froid** : les ventes lancées juste après un redémarrage des services sont lentes (p95 de la réservation jusqu'à 17,4 s, poste saturé) et ne sont pas comptées dans la comparaison des p95.

### Q8 : un service arrêté pendant la vente

18 requêtes par seconde envoyées à la passerelle (catalogue et file d'attente), puis le catalogue tué pendant 72 s.

| Mesure                                        | 13/12, avant la correction           | 14/12, après la [PR #46](https://github.com/AnecV8/TicketRush/pull/46) |
|-----------------------------------------------|--------------------------------------|------------------------------------------|
| Réponse d'une lecture du catalogue            | 502 après environ 50 s               | 502 en 2 s (7,2 s au plus)               |
| File d'attente (service en bon état)          | Sans réponse pendant 20 à 27 s       | Non touchée (0,1 s au plus)              |
| Catalogue nommé par une alerte                | 55 s (alerte 5xx)                    | 43 s (« Service muet »), 49 s (5xx)      |
| Trace en erreur dans Tempo                    | 13 s                                 | 2 s                                      |

Effet sur les SLO (13/12) : 870 erreurs pour un budget d'une heure de 659 requêtes à ce débit, soit **132 % du budget épuisé en 72 s**. Analyse complète : [post-mortem](../post-mortem/2026-12-13-panne-catalogue.md).

Depuis le 14/12, les alertes partent par courriel ([section 8](../arc42/08-concepts-transverses.md#alertes)) : catalogue tué, courriel « Service muet » reçu 30 s plus tard ; application web arrêtée, courriel reçu 27 s plus tard. Le [runbook](../runbook.md) décrit la reprise : `docker compose up -d --wait catalogue`, catalogue prêt 23 s plus tard.

### Q9 : panne de PostgreSQL puis de l'analytique

Pendant 2 min 30 s, 10 000 nouvelles ventes et 2 000 doublons (même `id`) publiés comme pour Q6.

- **PostgreSQL arrêté 26 s** : l'analytique réessaie ses lots toutes les 2 s ; le p95 de Q6 monte à 43 s, puis redescend.
- **Analytique tuée 31 s** : au redémarrage, `rpk group describe analytique` montre un retard de 2 400 messages, revenu à **0** en moins d'une minute.
- **Agrégats exacts** : 22 320 ventes uniques, identiques à la table `ventes_par_categorie` ; les 2 000 doublons sont écartés. ✅

Source : [section 10, Q9](../arc42/10-qualite.md#q9--rattrapage-de-lanalytique).

### PostgreSQL, Redis et Redpanda arrêtés

Première mesure (14/12, en écrivant le runbook) : PostgreSQL arrêté, les lectures du catalogue n'aboutissent plus, mais les conteneurs du catalogue et de l'analytique restent `healthy`. L'alerte sur les 5xx du catalogue arrive **73 s** après l'arrêt, et aucune alerte ne nomme `postgres` : l'objectif de Q8 est manqué.

Après l'ajout de l'alerte « Composant d'infrastructure muet » ([section 8](../arc42/08-concepts-transverses.md#alertes)), chaque composant arrêté par `docker compose stop` :

| Composant  | Courriel qui le nomme | Prêt après redémarrage | Courriel « [RESOLVED] » |
|------------|-----------------------|------------------------|-------------------------|
| PostgreSQL | 46 s                  | 7 s                    | 64 s après              |
| Redis      | 36 s                  | 7 s                    | 58 s après              |
| Redpanda   | 31 s                  | 12 s                   | 59 s après              |

Un démarrage à froid de toute la pile n'envoie aucun courriel. Procédure : [runbook](../runbook.md#composant-dinfrastructure-muet-depuis-plus-de-30-s).

## Défauts trouvés par les tests

| Test                       | Défaut                                                                                                                     | Correction                                                                                                                                      |
|----------------------------|----------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------|
| Q4, 3 000 arrivées/min     | Passerelle lente avec les threads virtuels : p95 de 4,7 s, processeur presque au repos                                     | Pool de threads classique de Tomcat : p95 de 33 ms ([ADR 0008](../adr/0008-technologie-passerelle.md))                                          |
| Q12, premier essai         | 358 comptes admis deux fois : deux tours d'admission se chevauchaient                                                      | Verrou tenu pendant tout le tour ([ADR 0010](../adr/0010-file-attente.md))                                                                      |
| Q6, premier essai          | Seaux de l'histogramme trop larges : 4,75 s lus quel que soit le délai                                                     | Seaux resserrés autour de 4 s                                                                                                                   |
| Q8, 13/12                  | Un service arrêté bloquait toute la passerelle, file d'attente comprise                                                    | Délai de connexion de 2 s ([PR #46](https://github.com/AnecV8/TicketRush/pull/46), [post-mortem](../post-mortem/2026-12-13-panne-catalogue.md)) |
| Q4, 14/12, au démarrage    | La file d'attente ne lisait qu'1 partition sur 3 de `catalogue.evenements` pendant 5 min : environ 2 ventes sur 3 ignorées | Topics créés avec leurs 3 partitions avant les services ([PR #68](https://github.com/AnecV8/TicketRush/pull/68))                                |
| Panne de PostgreSQL, 14/12 | Composant arrêté nommé par aucune alerte ; 5xx du catalogue signalées après 73 s seulement                                 | Alerte « Composant d'infrastructure muet » sur PostgreSQL, Redis et Redpanda : courriel en 31 à 46 s                                            |
| Q1, premier essai, 14/12   | Docker arrêté après 22 s : le script k6 recopiait tout son fichier de données à chaque lecture (cause probable)            | Une entrée par place et par jeton ([#74](https://github.com/AnecV8/TicketRush/issues/74), [PR #75](https://github.com/AnecV8/TicketRush/pull/75)) |
| Q1, deuxième essai, 14/12  | 260 paiements sur 4 705 inattendus : clé d'idempotence réutilisée d'une vente à l'autre par le script (cause probable)     | Clé propre à chaque vente (PR #75) : 0 paiement inattendu le 15/12 sur deux ventes avec les mêmes comptes                                       |
| Q7, 15/12                  | La passerelle appelait jusqu'à 29 s une instance de réservation arrêtée, alors qu'une autre fonctionnait                   | Adresse des services gardée 5 s au lieu de 30 s : reprise en 3 à 4 s                                                                            |
| Q6, 15/12                  | Le relais de la réservation publiait 20 ventes par lot, moins vite que les ventes au pic : jusqu'à 17 s de retard          | Lots de 200 ventes : p95 de 1,5 s au lieu de 6,7 à 16,3 s                                                                                       |
