# Revue ATAM allégée

| Champ         | Valeur                                                                                                      |
|---------------|-------------------------------------------------------------------------------------------------------------|
| Date          | Du 14/12/2026 au À REMPLIR                                                                                  |
| Participantes | Mariam (analyse et compte rendu), Basma (accès), Sihem (vente)                                              |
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
| Cache-aside du catalogue dans Redis, expiration 5 s                       | 0011       | Q14                    |
| Analytique : consommateur idempotent par lots, agrégats PostgreSQL, SSE   | 0007       | Q6, Q9                 |
| OpenTelemetry, otel-lgtm, SLO et alertes versionnés                       | 0002       | Q8                     |
| Application web servie par nginx, API appelée par la même origine         | 0012       | Q4, Q5, Q11            |

## Analyse des scénarios

Préparée à partir du dépôt, puis relue par chacune pour sa partie. Une ligne marquée « à confirmer » n'est gardée que si sa responsable la valide.

### Q1 — Zéro survente (H,H)

- **Approches** : contrôle d'admission devant la vente (ADR 0005, ADR 0010).
- **Risque** : aucun ADR ne fixe encore la cohérence du stock (verrou, compteur atomique ou contrainte unique), et le service de réservation n'est pas dans `src/`. Le scénario le plus important repose sur une décision qui n'est pas prise. À confirmer : date de l'ADR de Sihem.
- **Point de sensibilité** : N, le débit d'admission (ADR 0010, risque R3).

### Q2 — Latence de réservation au pic (H,H)

- **Compromis Q2 / Q6** : taille et attente des lots de l'analytique (ADR 0007). Des lots plus gros soulagent PostgreSQL, donc la réservation, mais retardent l'affichage.
- **Compromis Q2 / Q4** : N. Trop haut, la réservation sature ; trop bas, l'attente s'allonge et des places restent invendues (ADR 0010).
- **Risques** : R4 et D11 (agrégats de l'analytique dans l'instance PostgreSQL de la réservation), R1 (un seul poste).
- **Non mesuré** : pas de réservation, donc pas de p95. À confirmer : la capacité visée par Sihem pour fixer N.

### Q3 — Panne du prestataire de paiement (H,H)

- **Approches prévues** : saga avec compensations et boîte d'envoi (ADR 0005, conséquences).
- **Risque** : l'ADR de la saga et le prestataire simulé n'existent pas encore. À confirmer par Sihem.
- **Non-risque partiel** : la boîte d'envoi du catalogue (ADR 0009) montre le pattern ; la réservation pourra le reprendre.

### Q4 — 50 000 arrivées en une minute (H,M), mesuré ❌

- **Mesure** : le poste tient 8 000 arrivées par minute ; à 50 000, la passerelle sature (p95 de 15,4 s, 73 % des arrivées non envoyées par k6).
- **Compromis Q4 / Q8** : pool de 200 fils de Tomcat plutôt que threads virtuels (ADR 0008). À 3 000 arrivées par minute, p95 de 33 ms au lieu de 4,7 s, mais un service bloqué occupe les fils et peut bloquer toute la passerelle (Q8) : limité par le délai de connexion de 2 s, reste l'action A7 du [post-mortem](post-mortem/2026-12-13-panne-catalogue.md).
- **Risques** : R6 (passerelle, point de passage unique), R1 (le poste mesure le poste plus que l'architecture).
- **Non-risque** : la file d'attente elle-même n'est pas le goulot (section 10).

### Q6 — Fraîcheur de l'analytique (H,H), mesuré ✅

- **Mesure** : p95 de 0,85 s pour 5 s visées, sur 12 000 ventes en une minute.
- **Point de sensibilité** : lots et période d'envoi SSE (ADR 0007), compromis avec Q2.
- **Risque** : R9, les entrées dans la file (au moins 50 000) passent par le même groupe de consommateurs que les ventes. Mesure faite sans la réservation réelle.

### Q7 — Arrêt d'une instance de réservation (H,H)

- **Approches** : passerelle sans état, plusieurs instances de réservation (ADR 0004, ADR 0008).
- **Risques** : R8 (démarrage de la JVM au-delà de 30 s) ; action A7 du [post-mortem](post-mortem/2026-12-13-panne-catalogue.md) : un service qui accepte la connexion puis ne répond plus bloque encore la passerelle (pas de délai de lecture, à cause du flux SSE).
- **Non mesuré** : dépend du service de réservation.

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

Validés par Basma, à confirmer par Sihem :

1. **La vente n'est pas encore construite.** Q1, Q2, Q3 et Q7, quatre des cinq scénarios (H,H), reposent sur le service de réservation et sur des ADR à écrire (cohérence du stock, saga). Leurs risques ne peuvent pas encore être mesurés.
2. **La passerelle concentre les risques.** Goulot du pic (Q4 ❌), elle a propagé la panne d'un service (Q8) et reste sans délai de lecture (A7). Toute requête de l'application web y passe aussi (ADR 0012).
3. **Un seul poste et des composants à une seule instance.** Redpanda, PostgreSQL, Redis, Keycloak (R5, R11, R12, R15) ; les mesures de charge mesurent surtout le poste (R1).

## Déroulement

Faute de créneau commun, la revue s'est faite par écrit. Mariam a préparé l'analyse à partir du dépôt ; Basma et Sihem ont relu les scénarios de leur partie dans la pull request, en validant, corrigeant ou complétant chaque point. Leurs remarques sont reprises ci-dessus. Le service de réservation n'étant pas encore commencé, ses scénarios (Q1, Q2, Q3, Q7) sont analysés sur les décisions déjà écrites, et ce qui manque est noté comme risque.

## Décisions et actions

| #  | Décision ou action                                                                                                                  | Responsable | Échéance   | Suivi           |
|----|-------------------------------------------------------------------------------------------------------------------------------------|-------------|------------|-----------------|
| V1 | ADR 0001, 0002, 0003 et 0007 passent à « Accepté »                                                                                  | Mariam      | 14/12/2026 | Fait (cette PR) |
| V2 | ADR 0005, 0006, 0008, 0009, 0010 et 0012 passent à « Accepté »                                                                      | Basma       | 14/12/2026 | Fait (cette PR) |
| V3 | ADR 0011 reste « Proposé » : le sujet demande CQRS pour le catalogue ; reprise avec une table de lecture, puis mise à jour de l'ADR | Basma       | À REMPLIR  | À faire         |
| V4 | ADR 0004 reste « Proposé » jusqu'à la confirmation du découpage de la vente par Sihem                                               | Sihem       | À REMPLIR  | À faire         |
| V5 | ADR de la cohérence du stock (Q1) et de la saga (Q3)                                                                                | Sihem       | À REMPLIR  | À faire         |
