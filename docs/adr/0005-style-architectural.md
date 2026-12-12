# ADR 0005 — Services événementiels en nombre réduit, hexagonaux à l'intérieur

Statut : Proposé

Date : 2026-12-12

Scénario(s) de qualité concerné(s) : Q1, Q2, Q3, Q4, Q7, Q8, Q10, Q12

## Contexte
À l'ouverture d'une vente, tout le monde arrive en même temps : la file d'attente doit encaisser 50 000 arrivées en une minute (Q4), alors que la réservation ne reçoit que les acheteurs admis et doit répondre en moins d'une seconde au p95 (Q2) sans jamais vendre deux fois une place (Q1).
Les pannes doivent rester locales : le prestataire de paiement peut tomber (Q3), une instance de réservation peut être arrêtée par le comité en pleine vente (Q7), et on doit voir tout de suite quel composant est en cause (Q8).
L'équipe compte trois personnes à temps partiel (contrainte G2), qui doivent toutes pouvoir expliquer l'ensemble (G4), sur un seul poste qui fait aussi tourner le test de charge (T2) ; voir la [section 2](../arc42/02-contraintes.md).
Le style par défaut recommandé pour une petite équipe est le monolithe modulaire : il faut donc justifier par des scénarios tout écart vers un système distribué.
L'[ADR 0004](0004-decoupage-services.md) fixe déjà les frontières (un service par contexte délimité) et renvoie à cet ADR pour le style d'ensemble.

## Décision
TicketRush est un petit ensemble de services, un par contexte délimité ([ADR 0004](0004-decoupage-services.md)) : Catalogue, File d'attente, Réservation et paiement, Analytique, plus une passerelle d'API. Trois règles fixent le style :

1. **Événementiel entre domaines.** Un service publie ses faits sur son topic Redpanda ([ADR 0001](0001-broker-evenements.md)) ; les autres réagissent. L'utilisateur parle en synchrone (HTTP) à la passerelle, qui route vers un seul service. Les règles détaillées de communication relèvent d'un ADR « Communication » à venir.
2. **Contrôle d'admission devant la vente.** La file d'attente virtuelle est un service à part, placé avant la réservation : elle accepte vite tout le monde et ne laisse passer que le débit que la réservation sait traiter (lissage par file d'attente).
3. **Hexagonal à l'intérieur de chaque service.** Le domaine (Java pur) déclare ses ports ; l'infrastructure (web, PostgreSQL, Redis, Kafka) les implémente. Les paquets `domaine`, `application` et `infrastructure` du [gabarit de service](../../src/gabarit-service/README.md), et le sens de leurs dépendances, sont vérifiés par ArchUnit en CI.

Les services sont sans état en mémoire (état dans PostgreSQL ou Redis) : n'importe quelle instance traite n'importe quelle requête, ce qui permet d'en ajouter ou d'en perdre une (Q4, Q7).

Cet ADR ne fixe que le style d'ensemble. Les patterns propres à un seul service ont chacun leur ADR, justifié par ses propres scénarios : la lecture du catalogue en cache (Q14, [ADR 0011](0011-cache-catalogue.md)), l'algorithme d'admission de la file d'attente (Q4, Q12), la cohérence du stock, la saga de paiement et l'outbox de la réservation (Q1, Q3).

## Alternatives écartées
- **Monolithe modulaire** (le choix par défaut du cours) : un déployable, des appels en mémoire, des transactions locales et beaucoup moins d'exploitation, ce qui conviendrait à une équipe de trois. Écarté parce que la file d'attente et la réservation n'ont ni la même charge ni le même rythme de mise à l'échelle (Q2, Q4) ; parce qu'arrêter une instance couperait aussi le catalogue et la file (Q7) ; et parce que l'injection de panne en soutenance ne montrerait qu'un seul bloc (Q8). C'est le compromis principal de cet ADR.
- **Monolithe en couches** : le plus simple au départ, mais le domaine y dépend de la base et du framework, ce qui rend les règles de cohérence du stock (Q1) difficiles à tester seules ; et il a les mêmes limites que le monolithe modulaire sur Q4 et Q7.
- **Microservices fins** (un service pour le paiement, l'émission du billet, la lecture du catalogue…) : chaque frontière ajoute une étape de saga et des messages à surveiller, sans scénario qui le demande ; trop de JVM pour un seul poste (T2) et pour trois personnes (G2).
- **Serverless** : adapté aux charges irrégulières, mais le démarrage à froid tombe précisément au pic d'ouverture (Q4), et le système doit tourner hors ligne sur un poste en soutenance (T7).
- **Architecture de cellules** (plusieurs copies indépendantes du système) : limite l'effet d'une panne, mais une vente porte sur un seul stock de places, qu'on ne peut pas répartir entre cellules sans risquer la survente (Q1). Pertinent plus tard pour isoler des ventes entre elles.

## Conséquences
- **+** Chaque service est mis à l'échelle selon sa propre charge : plusieurs instances de file d'attente et de réservation au pic, une seule pour le catalogue et l'analytique (Q2, Q4).
- **+** La file d'attente protège la réservation du pic : la réservation travaille à débit connu, ce qui rend Q1 et Q2 tenables ensemble ; l'ordre d'admission est maîtrisé en un seul endroit (Q12).
- **+** Une panne reste dans son service et se voit par son nom dans les traces (Q3, Q7, Q8).
- **+** Un nouveau consommateur s'abonne à un topic sans modifier le producteur (Q10, principe ouvert / fermé à l'échelle du système).
- **+** Le domaine hexagonal se teste sans base ni broker : les règles de réservation et d'admission ont des tests unitaires rapides.
- **−** Toute la complexité d'un système distribué : cohérence à terme, saga et compensations, outbox, consommateurs idempotents, contrats d'événements versionnés.
- **−** Risque de monolithe distribué si les services se mettent à s'appeler en chaîne. Parades : pas d'appel HTTP entre services sans ADR ([ADR 0004](0004-decoupage-services.md)), une base ou un schéma par service, fonctions de fitness sur les dépendances et les contrats en CI.
- **−** Plus de conteneurs et de JVM sur le poste du test de charge : mémoire limitée par conteneur ([ADR 0003](0003-stack-technique.md)).
- **−** Observabilité obligatoire, et non optionnelle : sans traces distribuées, un parcours d'achat est impossible à suivre ([ADR 0002](0002-stack-observabilite.md)).
- **Point de sensibilité** : le débit d'admission de la file d'attente. Trop haut, la réservation sature (Q2) ; trop bas, les places restent invendues et l'attente s'allonge (Q4). Il sera fixé et mesuré par l'ADR de la file d'attente.
