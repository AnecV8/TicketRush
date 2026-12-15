# Revue ATAM allégée

| Champ         | Valeur                                                                                                      |
|---------------|-------------------------------------------------------------------------------------------------------------|
| Date          | 14/12/2026                                                                                                  |
| Participantes | Mariam (analyse et compte rendu), Basma (accès), Siham (vente)                                              |
| Version revue | `main` au commit `d184807`                                                                                  |
| Méthode       | ATAM allégée, menée par écrit : analyse préparée par Mariam, puis relue et complétée par chacune dans la PR |

## Objet

Vérifier, avant le rendu final, que les décisions d'architecture tiennent les scénarios de qualité prioritaires, et repérer ce qui les met en danger. La revue ne remplace pas les mesures de la [section 10](arc42/10-qualite.md) : elle s'appuie dessus.

Vocabulaire ATAM :

- **Point de sensibilité** : un réglage ou une décision dont dépend fortement une qualité.
- **Compromis** : un point de sensibilité qui joue sur deux qualités en sens contraire.
- **Risque** : une décision, ou une absence de décision, qui peut empêcher d'atteindre un scénario.
- **Non-risque** : une décision dont on a vérifié qu'elle tient le scénario.

## Entrées

- Objectifs métier O1 à O5 ([section 1](arc42/01-introduction-objectifs.md)) et arbre d'utilité ([section 10](arc42/10-qualite.md)).
- Approches : ADR 0001 à 0012 ([décisions](adr/)), vue des conteneurs ([C4](c4/workspace.dsl)).
- Mesures : résultats de Q4, Q6, Q8, Q9, Q12 et Q13 ([section 10](arc42/10-qualite.md)), [post-mortem](post-mortem/README.md).
- Risques R1 à R15 et dette D1 à D17 ([section 11](arc42/11-risques-dette.md)).

## Approches architecturales

| Approche                                                                  | ADR        | Scénarios servis       |
|---------------------------------------------------------------------------|------------|------------------------|
| Un service par contexte délimité, passerelle comme seul point d'entrée    | 0004, 0005 | Q4, Q7, Q8, Q10        |
| Événements entre domaines sur Redpanda, boîte d'envoi côté producteur     | 0001, 0009 | Q3, Q9, Q10            |
| File d'attente dans Redis, tirage au sort, admission à débit fixe N       | 0010       | Q2, Q4, Q12, Q13       |
| Jetons signés vérifiés à la passerelle et dans chaque service             | 0006       | Q5, Q13                |
| Passerelle servlet, pool de 200 fils, délai de connexion de 2 s           | 0008       | Q4, Q8                 |
| Modèle de lecture séparé (CQRS) et cache Redis, expiration 5 s            | 0011       | Q14                    |
| Analytique : consommateur idempotent par lots, agrégats PostgreSQL, SSE   | 0007       | Q6, Q9                 |
| OpenTelemetry, otel-lgtm, SLO et alertes versionnés                       | 0002       | Q8                     |
| Application web servie par nginx, API appelée par la même origine         | 0012       | Q4, Q5, Q11            |

## Analyse des scénarios

Préparée à partir du dépôt, puis relue par chacune pour sa partie.

### Q1 — Zéro survente (H,H)

- **Approches** : contrôle d'admission devant la vente (ADR 0005, ADR 0010).
- **Approches** (ajoutées par Siham) : stock des places uniquement dans PostgreSQL, bloqué par une mise à jour conditionnelle `LIBRE → BLOQUEE` en une transaction, tout ou rien ; la table des billets, avec la place en clé primaire, est une seconde barrière ([ADR 0013](adr/0013-coherence-stock.md)).
- **Non-risque** : preuve SQL de concurrence, 50 000 acheteurs sur 5 000 places : 0 place vendue deux fois, 0 interblocage ([section 10](arc42/10-qualite.md)).
- **Mesure du 15/12** (action V6) : test k6 de bout en bout, 50 000 acheteurs à 50 par seconde : 4 990 places vendues, 4 990 billets, 0 survente ([rapport](rapports/charge-et-resilience.md#q1-et-q2--zéro-survente-et-latence-de-réservation)).
- **Risque restant** : aucun test de la CI ne protège la requête de blocage (dette D19).
- **Point de sensibilité** : N, le débit d'admission (ADR 0010, risque R3).

### Q2 — Latence de réservation au pic (H,H)

- **Compromis Q2 / Q6** : taille et attente des lots de l'analytique (ADR 0007). Des lots plus gros soulagent PostgreSQL, donc la réservation, mais retardent l'affichage.
- **Compromis Q2 / Q4** : N. Trop haut, la réservation sature ; trop bas, l'attente s'allonge et des places restent invendues (ADR 0010).
- **Risques** : R4 et D11 (agrégats de l'analytique dans l'instance PostgreSQL de la réservation), R1 (un seul poste).
- **Mesure du 15/12** (action V6) : p95 de 21,6 ms à 50 demandes par seconde. À 200, la passerelle s'arrête et le p95 atteint 29,96 s ([rapport](rapports/charge-et-resilience.md#q1-et-q2--zéro-survente-et-latence-de-réservation)). Basma garde donc N = 50 (R3, action V7) : Q2 est tenu, mais la réservation utilise déjà environ 500 Mo sur 512.

### Q3 — Panne du prestataire de paiement (H,H)

- **Approches** : saga orchestrée par la réservation, prestataire appelé hors transaction avec une clé d'idempotence, délais et disjoncteur, boîte d'envoi ([ADR 0014](adr/0014-saga-paiement.md)) ; prestataire simulé instable (`src/paiement-simule`).
- **Non-risque** : couvert par les tests de la saga (prestataire indisponible, paiement refusé, aucun double débit) et, depuis le 15/12, en charge (action V8) : prestataire arrêté 62 s pendant la vente, 0 place perdue ni vendue deux fois ([rapport](rapports/charge-et-resilience.md#q3--prestataire-de-paiement-arrêté-pendant-la-vente)).
- **Risque** : D18, un paiement accepté après l'expiration de la réservation n'est ni confirmé ni remboursé.

### Q4 — 50 000 arrivées en une minute (H,M), mesuré ❌

- **Mesure** : le poste tient 8 000 arrivées par minute ; à 50 000, la passerelle sature (p95 de 15,4 s, 73 % des arrivées non envoyées par k6).
- **Compromis Q4 / Q8** : pool de 200 fils de Tomcat plutôt que threads virtuels (ADR 0008). À 3 000 arrivées par minute, p95 de 33 ms au lieu de 4,7 s, mais un service bloqué occupe les fils et peut bloquer toute la passerelle (Q8) : limité par le délai de connexion de 2 s, reste l'action A7 du [post-mortem](post-mortem/2026-12-13-panne-catalogue.md).
- **Risques** : R6 (passerelle, point de passage unique), R1 (le poste mesure le poste plus que l'architecture).
- **Non-risque** : la file d'attente elle-même n'est pas le goulot (section 10).

### Q6 — Fraîcheur de l'analytique (H,H), mesuré ✅

- **Mesure** : p95 de 0,85 s pour 5 s visées, sur 12 000 ventes en une minute, sans la réservation réelle (13/12).
- **Mesure du 15/12**, de bout en bout : p95 de 1,5 s avec la réservation réelle, après correction du relais ([rapport](rapports/charge-et-resilience.md#q6--fraîcheur-de-lanalytique)).
- **Point de sensibilité** : lots et période d'envoi SSE (ADR 0007), compromis avec Q2.
- **Point de sensibilité** (trouvé par la mesure) : la taille des lots du relais de la réservation (ADR 0014). À 20, il publiait moins vite que les ventes au pic et le p95 montait jusqu'à 16,3 s ; réglée à 200.
- **Risque** : R9, les entrées dans la file (au moins 50 000) passent par le même groupe de consommateurs que les ventes. Les mesures de Q6 ne comprennent pas ce pic d'entrées.

### Q7 — Arrêt d'une instance de réservation (H,H)

- **Approches** : passerelle sans état, plusieurs instances de réservation (ADR 0004, ADR 0008).
- **Risques** : R8 (démarrage de la JVM au-delà de 30 s) ; action A7 du [post-mortem](post-mortem/2026-12-13-panne-catalogue.md) : un service qui accepte la connexion puis ne répond plus bloque encore la passerelle (pas de délai de lecture, à cause du flux SSE).
- **Approche confirmée par Siham** : les réservations d'une instance arrêtée sont reprises par l'expiration des autres, avec un verrou optimiste ([ADR 0014](adr/0014-saga-paiement.md)).
- **Mesure du 15/12** (action V9) : avec deux instances, la vente reprend en 3 s après l'arrêt de l'une d'elles, sans réservation confirmée perdue ([rapport](rapports/charge-et-resilience.md#q7--une-instance-de-réservation-arrêtée-pendant-la-vente)).
- **Point de sensibilité** (trouvé par la mesure) : la durée pendant laquelle la passerelle garde l'adresse d'un service. À 30 s, la reprise prenait jusqu'à 29 s ; réglée à 5 s.

### Q8 — Diagnostic d'une panne (H,M), mesuré ✅

- **Non-risque** : le service arrêté est nommé en moins d'une minute (alertes « Service muet » et 5xx).
- **Leçon** : la panne d'un service bloquait toute la passerelle ; corrigé par un délai de connexion de 2 s ([post-mortem](post-mortem/2026-12-13-panne-catalogue.md)).

### Q12 et Q13 — Équité et robots (H,M), mesurés ✅

- **Non-risques** : 0 inversion d'ordre ; 1 000 entrées en double ramenées à 1 position ; 1 200 jetons invalides refusés sur 1 200.
- **Point de sensibilité** : durée de vie du jeton d'admission (ADR 0006). Trop courte, des acheteurs perdent leur tour pendant le paiement ; trop longue, un jeton volé sert plus longtemps.
- **Risques** :
  - R14 : création de nombreux comptes par un robot, non couverte ;
  - R15 : Redis est sans persistance ; s'il redémarre pendant la vente, la file et les jetons en cours sont perdus (ADR 0010) ;
  - D16 : la clé de test du jeton d'admission est versionnée dans le dépôt, donc quiconque lit le dépôt peut fabriquer un jeton. Acceptable en local, pas en production.

## Thèmes de risque

Validés par Basma et Siham :

1. **La vente n'était pas construite au début de la revue.** Q1, Q2, Q3 et Q7, quatre des cinq scénarios (H,H), reposaient sur des ADR à écrire. En partie levé pendant la revue : le service et les ADR 0013, 0014 et 0015 existent. Les quatre scénarios sont mesurés depuis le 15/12.
2. **La passerelle concentre les risques.** Goulot du pic (Q4 ❌), elle a propagé la panne d'un service (Q8) et reste sans délai de lecture (A7). Toute requête de l'application web y passe aussi (ADR 0012).
3. **Un seul poste et des composants à une seule instance.** Redpanda, PostgreSQL, Redis, Keycloak (R5, R11, R12, R15) ; les mesures de charge mesurent surtout le poste (R1).

## Déroulement

Faute de créneau commun, la revue s'est faite par écrit. Mariam a préparé l'analyse à partir du dépôt ; Basma et Siham ont relu les scénarios de leur partie dans la pull request, en validant, corrigeant ou complétant chaque point. Leurs remarques sont reprises ci-dessus. Le service de réservation n'était pas commencé au début de la revue : ses scénarios (Q1, Q2, Q3, Q7) ont d'abord été analysés sur les décisions déjà écrites. Siham les a complétés avec ses ADR et son service, livrés le même jour (#73).

## Décisions et actions

| #  | Décision ou action                                                                                    | Responsable        | Échéance       | Suivi                |
|----|-------------------------------------------------------------------------------------------------------|--------------------|----------------|----------------------|
| V1 | ADR 0001, 0002, 0003 et 0007 passent à « Accepté »                                                    | Mariam             | 14/12/2026     | Fait (cette PR)      |
| V2 | ADR 0005, 0006, 0008, 0009, 0010 et 0012 passent à « Accepté »                                        | Basma              | 14/12/2026     | Fait (cette PR)      |
| V3 | ADR 0011 révisé (CQRS du catalogue, #60) et passé à « Accepté »                                       | Basma              | 14/12/2026     | Fait (#60)           |
| V4 | Découpage de la vente confirmé : ADR 0004 passé à « Accepté », sa ligne Réservation corrigée (#73)    | Siham              | 14/12/2026     | Fait (cette PR, #73) |
| V5 | ADR 0013 (cohérence du stock), ADR 0014 (saga de paiement) et ADR 0015 (communication)                | Siham              | 14/12/2026     | Fait (#73)           |
| V6 | Lancer le test k6 de Q1 sur la pile complète : zéro survente et p95 de la réservation (Q2)            | Mariam             | Avant le rendu | Fait (15/12/2026)    |
| V7 | Fixer N, le débit d'admission, d'après le p95 de la réservation mesuré en V6 (R3)                     | Basma, avec Siham  | Après V6       | Fait (N = 50, #77)   |
| V8 | Mesurer Q3 en charge : prestataire arrêté pendant la vente, 0 place perdue ni vendue deux fois        | Siham, avec Mariam | Avant le rendu | Fait (15/12/2026)    |
| V9 | Mesurer Q7 : deux instances de la réservation, une arrêtée pendant la vente, reprise en moins de 30 s | Mariam, avec Siham | Avant le rendu | Fait (15/12/2026)    |
