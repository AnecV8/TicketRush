# ADR 0004 — Un service par contexte délimité

Statut : Proposé

Date : 2026-12-11

Scénario(s) de qualité concerné(s) : Q1, Q2, Q3, Q4, Q7, Q8, Q9, Q10

## Contexte
TicketRush doit vendre 5 000 places à 50 000 acheteurs arrivés en même temps, sans survente (Q1), avec une réservation en moins d'une seconde au p95 (Q2) et une file d'attente qui affiche la position en moins de 2 s (Q4).
Le projet compte quatre modules : Catalogue, File d'attente, Réservation et paiement, Analytique temps réel. Ils sont développés en parallèle par trois personnes.
Les modules n'ont ni la même charge ni les mêmes pannes : au pic, la file d'attente reçoit tout le monde, la réservation seulement les acheteurs admis, et le prestataire de paiement peut tomber (Q3) sans que le reste doive s'arrêter.
La documentation déjà acceptée suppose un service par module : un nom `OTEL_SERVICE_NAME` et un topic `<contexte>.evenements` par module ([section 8](../arc42/08-concepts-transverses.md)), un conteneur par service ([section 7](../arc42/07-vue-deploiement.md)).
Cet ADR fixe les frontières et dit ce que chaque service possède. Le style d'ensemble (services communiquant par événements) est fixé par l'[ADR 0005](0005-style-architectural.md) ; les patterns propres à un seul service, comme le cache du catalogue ([ADR 0011](0011-cache-catalogue.md)), ont leur propre ADR.

## Décision
Chaque contexte délimité devient un service Spring Boot déployé à part, qui possède ses données et publie ses faits dans son propre topic Redpanda ([ADR 0001](0001-broker-evenements.md)).
Une passerelle d'API est le seul point d'entrée HTTP, et Keycloak gère l'identité.

| Contexte délimité       | Service (`OTEL_SERVICE_NAME`) | Topic publié              | Données possédées                                                     | Responsable |
|-------------------------|-------------------------------|---------------------------|-----------------------------------------------------------------------|-------------|
| Catalogue               | `catalogue`                   | `catalogue.evenements`    | Spectacles, salles et places (PostgreSQL)                             | Basma       |
| File d'attente          | `file-attente`                | `file-attente.evenements` | Ordre d'arrivée et positions (Redis)                                  | Basma       |
| Réservation et paiement | `reservation`                 | `reservation.evenements`  | Réservations, stock de places et outbox (PostgreSQL, [ADR 0013](0013-coherence-stock.md))       | Siham       |
| Analytique temps réel   | `analytique`                  | Aucun, consommateur seul  | Agrégats des ventes, stockage choisi par l'ADR « Traitement de flux » | Mariam      |
| —                       | `passerelle`                  | Aucun                     | Aucune                                                                | Basma       |

Règles qui découlent de ce découpage :

- Un service ne lit ni n'écrit les données d'un autre. En local, PostgreSQL est une seule instance, mais chaque service a son propre schéma et son propre utilisateur, propriétaire de ce schéma seulement. Dans Redis, chaque service préfixe ses clés par son nom.
- Entre services, on échange des événements, pas des appels HTTP : un service qui a besoin des données d'un autre en garde une copie, mise à jour depuis le topic de ce dernier (par exemple, la réservation suit `catalogue.evenements`). Un appel HTTP direct entre deux services demande un ADR.
- Réservation et paiement restent un seul service : l'attribution d'une place, sa réservation temporaire et l'écriture dans l'outbox se font dans une même transaction locale, et la saga de paiement part de là.

## Alternatives écartées
- Monolithe modulaire (une seule application, quatre modules séparés par des paquets et vérifiés par ArchUnit) : un seul déploiement, des appels en mémoire et des transactions communes entre modules, mais la file d'attente et la réservation ne pourraient plus être mises à l'échelle à part (Q2, Q4), arrêter une instance couperait aussi le catalogue et la file (Q7), et l'analytique ralentirait la vente pendant le pic. L'injection de panne en soutenance ne montrerait qu'un seul service (Q8).
- Découpage plus fin (paiement, émission du billet, lecture et écriture du catalogue dans des services séparés) : chaque frontière de plus ajoute une étape à la saga et des messages à surveiller, sans scénario de qualité qui le demande. Le paiement séparé de la réservation obligerait à garantir Q1 entre deux bases.
- File d'attente intégrée à la passerelle : un composant de moins, mais la passerelle porterait de l'état métier, et sa panne bloquerait aussi l'organisateur et le catalogue.

## Conséquences
- **+** Chaque service est mis à l'échelle selon sa charge : plusieurs instances de file d'attente et de réservation au pic, une seule pour le catalogue et l'analytique (Q2, Q4).
- **+** Une panne reste dans son service : paiement en échec, le catalogue et la file continuent (Q3) ; une instance de réservation arrêtée, les autres prennent le relais derrière la passerelle (Q7).
- **+** L'analytique relit `reservation.evenements` à son rythme et rattrape son retard après une panne, sans ralentir la vente (Q9).
- **+** Un nouveau consommateur s'abonne à un topic existant sans modifier les producteurs (Q10). Les fonctions de fitness le vérifient : ArchUnit pour les dépendances, compatibilité des contrats d'événements.
- **+** Un service par contexte et un nom par service : dans Grafana, la trace montre directement quel service est en cause (Q8).
- **+** Chaque membre développe, teste et déploie son service sans attendre les autres.
- **−** Une JVM par service, plus la passerelle, sur un poste qui fait aussi tourner k6 : il faut limiter la mémoire de chaque conteneur (ADR 0003).
- **−** Cohérence à terme : la copie du catalogue dans la réservation peut être en retard de quelques instants ; l'acheteur doit recevoir un refus explicite si une place n'est plus disponible.
- **−** Chaque événement est un contrat entre équipes : un changement incompatible demande une nouvelle version ([section 8](../arc42/08-concepts-transverses.md)).
- **−** L'isolation des données repose sur les droits PostgreSQL et les préfixes Redis, pas sur des instances séparées : si l'unique instance PostgreSQL tombe, le catalogue et la réservation s'arrêtent ensemble.
- **−** Si l'[ADR 0005](0005-style-architectural.md) change de style, cet ADR sera remplacé.