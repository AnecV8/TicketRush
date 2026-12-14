# Rapport des tests de charge et de résilience

Ce rapport rassemble les mesures des scénarios de qualité de la [section 10](../arc42/10-qualite.md) : ce qui a été mesuré, comment, avec quel résultat, et les défauts que ces tests ont fait trouver. Chaque résultat renvoie à sa source, où la méthode est détaillée.

**État au 14/12/2026** : la réservation et le paiement ne sont pas encore construits. Les scénarios qui en dépendent (Q1, Q2, Q3 et Q7), dont la preuve de cohérence demandée par le sujet (50 000 acheteurs sur 5 000 places, aucune survente), restent à mesurer : voir [À mesurer](#à-mesurer-réservation-et-paiement).

## Environnement de mesure

| Élément       | Valeur                                                                                                                                                                                                                         |
|---------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Poste         | Deux postes Windows différents, avec Docker Desktop et 8 Go de mémoire : celui de Basma (6 cœurs, partagé avec un autre projet) pour la première mesure de Q4 (12/12), celui de Mariam (8 processeurs) pour la seconde (14/12) |
| Pile          | Toute la pile de `docker-compose.yml` sur le poste de mesure ; chaque service Java limité à 512 Mo (contrainte T2, ADR 0003)                                                                                                   |
| Générateur    | k6, lancé dans le réseau Docker du projet ([`load-tests/`](../../load-tests/README.md))                                                                                                                                        |
| Observation   | Métriques, traces et journaux dans Grafana (ADR 0002), alertes de la [section 8](../arc42/08-concepts-transverses.md#alertes)                                                                                                  |
| Limite connue | k6 et toute la pile se partagent le même processeur : un seuil manqué mesure aussi le poste (risque R1, [section 11](../arc42/11-risques-dette.md))                                                                            |

## Synthèse

| Scénario | Type       | Mesure attendue                                                       | Résultat                                                               | État |
|----------|------------|-----------------------------------------------------------------------|------------------------------------------------------------------------|------|
| Q4       | Charge     | 50 000 arrivées en 1 min : p95 < 2 s, < 1 % d'erreurs                 | 40 013 servies sur 50 000, p95 de 3,91 s, 0 % d'erreur (14/12)         | ❌    |
| Q6       | Charge     | Vente affichée en moins de 5 s (p95)                                  | p95 de 0,85 s sur 12 000 ventes en 1 min                               | ✅    |
| Q12      | Charge     | 0 inversion entre arrivée et admission                                | 0 inversion sur 6 000 arrivées en 1 min                                | ✅    |
| Q13      | Sécurité   | 1 000 sessions ramenées à 1 ; 100 % des jetons invalides refusés      | 1 001 sessions ramenées à 1 ; 1 200 jetons refusés sur 1 200           | ✅    |
| Q14      | Charge     | Lecture du catalogue : p95 < 300 ms                                   | Vérifié en CI à 50 lectures par seconde (régression seulement)         | ✅    |
| Q8       | Résilience | Service en cause nommé en moins de 1 min                              | Catalogue tué : nommé à 43 s ; PostgreSQL, Redis, Redpanda : 31 à 46 s | ✅    |
| Q9       | Résilience | Retard rattrapé, compteurs exacts, aucun doublon                      | Retard de 2 400 messages revenu à 0 en moins de 1 min, agrégats exacts | ✅    |
| Q1       | Cohérence  | 0 place vendue deux fois, 50 000 acheteurs, 5 000 places              | À mesurer (réservation)                                                | —    |
| Q2       | Charge     | Réservation : p95 < 1 s                                               | À mesurer (réservation)                                                | —    |
| Q3       | Résilience | Prestataire de paiement en panne : 0 place perdue ni vendue deux fois | À mesurer (paiement)                                                   | —    |
| Q7       | Résilience | Instance de réservation arrêtée : reprise en moins de 30 s            | À mesurer (réservation)                                                | —    |

## Tests de charge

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

12 000 `VenteConfirmee` publiées en une minute (environ 200 par seconde) dans `reservation.evenements`, au format du contrat, par `rpk topic produce` : la réservation n'existe pas encore. Délai entre le `time` de l'événement et sa prise en compte : **p95 de 0,85 s**, p99 de 0,97 s, toutes les ventes comptées en moins de 1 s. ✅

La mesure couvre Redpanda et l'analytique, pas le relais de l'outbox de la réservation ni l'envoi SSE au navigateur. Source : [section 10, Q6](../arc42/10-qualite.md#q6--fraîcheur-de-lanalytique).

### Q12 : équité de l'admission

6 000 arrivées en une minute, services démarrés à froid. [`verifier-q12.mjs`](../../load-tests/verifier-q12.mjs) relit les événements de la file : **0 inversion** entre l'heure d'arrivée et le rang, **0 inversion** entre le rang et l'ordre d'admission, aucun acheteur admis deux fois. ✅

### Q13 : robots et rejeu de jetons

[`q13-robots.js`](../../load-tests/q13-robots.js) ouvre 1 001 sessions avec le même compte : ramenées à **1 position** (1 000 entrées en double). Puis 1 200 tentatives de réservation avec un jeton d'admission absent, illisible, falsifié, d'un autre émetteur, expiré ou d'un autre compte : **1 200 refusées**, chacune journalisée avec son motif. ✅

### Q14 : lecture du catalogue (fonction de fitness)

À chaque pull request, le job CI « Performance (Q14, catalogue) » lit la fiche d'un spectacle à 50 lectures par seconde pendant 1 min, à travers la passerelle, et échoue si le p95 atteint 300 ms. Essai local limité à 2 processeurs (13/12) : p95 de 23,7 ms ; avec Redis arrêté, 447 ms et 22 lectures abandonnées, et le job échoue comme prévu.

Ce test détecte une régression ; il ne prouve pas que Q14 tient au pic de 50 000 visiteurs. Source : [`load-tests/`](../../load-tests/README.md#q14-en-ci--fonction-de-fitness-de-performance).

## Tests de résilience

Les pannes sont injectées à la main sur une copie de la pile : `docker kill` pour un arrêt brutal, `docker compose stop` pour un arrêt propre.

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

## À mesurer (réservation et paiement)

Ces scénarios attendent le service de réservation. Ils seront ajoutés ici, avec la même présentation.

| Scénario | Test prévu                                                                                                   | Responsable    |
|----------|--------------------------------------------------------------------------------------------------------------|----------------|
| Q1       | k6 : 50 000 acheteurs sur 5 000 places, puis contrôle en base : 0 place vendue deux fois, au plus 5 000 billets | Siham          |
| Q2       | Seuils k6 sur la réservation des acheteurs admis : p95 < 1 s, moins de 1 % d'erreurs                          | Siham          |
| Q3       | Prestataire de paiement simulé en panne pendant la vente : 0 place perdue ni vendue deux fois                  | Siham          |
| Q7       | Une instance de réservation tuée pendant la vente : reprise en moins de 30 s, aucune réservation confirmée perdue | Mariam, avec Siham |
| Q6       | Remesuré de bout en bout, avec les ventes confirmées par la réservation (outbox comprise)                     | Mariam         |
