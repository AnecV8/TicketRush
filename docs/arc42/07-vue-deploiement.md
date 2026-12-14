# 7. Vue de déploiement

TicketRush tourne aujourd'hui dans deux environnements : le poste de développement et la CI. Une cible de production est décrite à titre d'hypothèse ; elle n'est pas déployée.

## 7.1 Environnement local

Tout le système est décrit dans [`docker-compose.yml`](../../docker-compose.yml) et se lance en une commande. Les services applicatifs sont construits à partir de leur `Dockerfile` au premier lancement ; la réservation y sera ajoutée de la même façon.

Infrastructure :

| Service         | Image                            | Rôle                                                                                          | Port(s) hôte     | Healthcheck                            | Persistance                                                                                   |
|-----------------|----------------------------------|-----------------------------------------------------------------------------------------------|------------------|----------------------------------------|-----------------------------------------------------------------------------------------------|
| `postgres`      | `postgres:16.4`                  | Base relationnelle, un schéma par service (ADR 0004)                                          | 5432             | `pg_isready`                           | Volume nommé `postgres-data`                                                                  |
| `redis`         | `redis:7.4`                      | Stockage en mémoire, usage précisé par les ADR des modules                                    | 6379             | `redis-cli ping`                       | Aucune                                                                                        |
| `redpanda`      | `redpandadata/redpanda:v24.2.7`  | Bus d'événements compatible Kafka (ADR 0001)                                                  | 19092            | `rpk cluster health`                   | Aucune                                                                                        |
| `keycloak`      | `quay.io/keycloak/keycloak:26.0` | Fournisseur d'identité (OIDC, ADR 0006)                                                       | 8180             | `/health/ready` (port de gestion 9000) | Aucune (base H2 interne) ; realm importé de `keycloak/` au démarrage                          |
| `observabilite` | `grafana/otel-lgtm:0.8.1`        | Collecteur OpenTelemetry, Prometheus, Tempo, Loki, Grafana (ADR 0002)                         | 3000, 4317, 4318 | Aucun                                  | Aucune ; tableaux de bord, alertes et configuration du collecteur chargés de `observabilite/` |
| `courriel`      | `axllent/mailpit:v1.21.8`        | Boîte de réception locale des courriels d'alerte de Grafana (Mailpit) : rien ne sort du poste | 8025             | Celui de l'image                       | Aucune                                                                                        |

Le conteneur `topics` (même image que Redpanda) crée au démarrage les topics `catalogue.evenements`, `file-attente.evenements` et `reservation.evenements`, avec 3 partitions, puis s'arrête. Le catalogue, la file d'attente et l'analytique ne démarrent qu'après sa réussite. `docker compose ps` ne le montre donc pas ; `docker compose ps -a` le montre arrêté (`Exited (0)`).

Services applicatifs :

| Service        | Construit depuis      | Rôle                                                                                                           | Port hôte                                     | Démarre quand                                                                         |
|----------------|-----------------------|----------------------------------------------------------------------------------------------------------------|-----------------------------------------------|---------------------------------------------------------------------------------------|
| `passerelle`   | `src/passerelle`      | Seul point d'entrée HTTP, vérifie le jeton d'accès (ADR 0004, ADR 0008)                                        | 8080 (variable `TICKETRUSH_PASSERELLE_PORT`)  | `keycloak` est prêt                                                                   |
| `catalogue`    | `src/catalogue`       | Spectacles et places, publie `catalogue.evenements` par une boîte d'envoi (ADR 0009)                           | Aucun : joignable par la passerelle seulement | `postgres`, `redis`, `redpanda` et `keycloak` sont prêts, `observabilite` est démarré |
| `file-attente` | `src/file-attente`    | File d'attente des ventes dans Redis, admission de N acheteurs par seconde et jeton d'admission (ADR 0010)     | Aucun : joignable par la passerelle seulement | `redis`, `redpanda` et `keycloak` sont prêts, `observabilite` est démarré             |
| `analytique`   | `src/analytique`      | Agrégats des topics du catalogue, de la réservation et de la file d'attente, tableau de bord en SSE (ADR 0007) | Aucun : joignable par la passerelle seulement | `postgres`, `redpanda` et `keycloak` sont prêts, `observabilite` est démarré          |
| `reservation`  | `src/reservation`     | Stock de places, saga de paiement et billets, publie `reservation.evenements` par une boîte d'envoi (ADR 0013, ADR 0014) | Aucun : joignable par la passerelle seulement | `postgres`, `redpanda`, `keycloak` et `paiement-simule` sont prêts, `topics` a fini, `observabilite` est démarré |
| `paiement-simule` | `src/paiement-simule` | Prestataire de paiement simulé et instable (contrainte T5), réglé par `TICKETRUSH_TAUX_REFUS`, `TICKETRUSH_TAUX_PANNE`, `TICKETRUSH_LATENCE_PAIEMENT_MS` | Aucun : appelé par la réservation seulement   | Tout de suite |
| `frontend`     | `src/frontend`        | Application web servie par nginx, qui renvoie `/api/**` vers la passerelle (ADR 0003, ADR 0012)                | 5173                                          | `passerelle` est démarrée                                                             |
| `gabarit`      | `src/gabarit-service` | Modèle de service, lancé seulement avec le profil `gabarit`                                                    | 8099                                          | `observabilite` est démarré                                                           |

Chaque service Java a son healthcheck dans son `Dockerfile` (`/actuator/health/readiness`), sa mémoire limitée à 512 Mo (contrainte T2, ADR 0003), et, s'il en a, ses données dans son propre schéma PostgreSQL. Le conteneur `frontend`, lui, a son healthcheck dans `docker-compose.yml` et sa mémoire limitée à 64 Mo. Le prestataire de paiement simulé, un seul fichier Java sans Spring, a son propre healthcheck (`/sante`) et 256 Mo.

## 7.2 Réseau

Tous les services partagent le réseau par défaut de Docker Compose et se joignent par leur nom de service.

Redpanda expose deux adresses, car un client Kafka se reconnecte à l'adresse que le broker lui annonce, pas à celle qu'il a utilisée au départ :

| Client                      | Adresse à utiliser | Annoncée par le listener |
|-----------------------------|--------------------|--------------------------|
| Conteneur du réseau Compose | `redpanda:9092`    | `internal`               |
| Poste hôte (outil, test k6) | `localhost:19092`  | `external`               |

Les autres adresses utiles :

| Usage                                         | Depuis un conteneur    | Depuis l'hôte           |
|-----------------------------------------------|------------------------|-------------------------|
| API de TicketRush (passerelle)                | `passerelle:8080`      | `http://localhost:8080` |
| Catalogue, sans passer par la passerelle      | `catalogue:8080`       | —                       |
| File d'attente, sans passer par la passerelle | `file-attente:8080`    | —                       |
| Analytique, sans passer par la passerelle     | `analytique:8080`      | —                       |
| Envoi de télémétrie OTLP (gRPC)               | `observabilite:4317`   | `localhost:4317`        |
| Envoi de télémétrie OTLP (HTTP)               | `observabilite:4318`   | `localhost:4318`        |
| Grafana                                       | —                      | `http://localhost:3000` |
| Courriels d'alerte (Mailpit)                  | `courriel:1025` (SMTP) | `http://localhost:8025` |
| Console Keycloak                              | `keycloak:8080`        | `http://localhost:8180` |

Keycloak est publié sur le port 8180 pour laisser le port 8080 à la passerelle.

Keycloak n'annonce qu'une adresse publique, `http://localhost:8180` (`KC_HOSTNAME`) : tous les jetons portent l'émetteur `http://localhost:8180/realms/ticketrush`, qu'ils aient été demandés depuis le navigateur ou depuis un conteneur. Les services récupèrent les clés de vérification par le réseau interne (`keycloak:8080`, permis par `KC_HOSTNAME_BACKCHANNEL_DYNAMIC`), mais attendent cet émetteur-là.

## 7.3 Commandes

| Action                                                     | Commande                                        |
|------------------------------------------------------------|-------------------------------------------------|
| Télécharger les images (premier lancement)                 | `docker compose pull`                           |
| Démarrer et attendre que les services soient prêts         | `docker compose up -d --wait`                   |
| Reconstruire un service après une modification de son code | `docker compose up -d --build --wait <service>` |
| Lancer aussi le gabarit de service                         | `docker compose --profile gabarit up -d --wait` |
| Voir l'état des services                                   | `docker compose ps`                             |
| Lire les logs d'un service                                 | `docker compose logs <service>`                 |
| Arrêter en gardant les données                             | `docker compose down`                           |
| Arrêter et effacer les données PostgreSQL                  | `docker compose down -v`                        |

`--wait` attend l'état `healthy` pour tous les services qui ont un healthcheck, dont Keycloak et les services applicatifs, et seulement l'état `running` pour l'observabilité (dette D5). Au premier lancement, la construction des services Java (Maven dans Docker) demande un accès au réseau.

## 7.4 Environnement de CI

La CI (GitHub Actions, `.github/workflows/ci.yml`) tourne sur des runners `ubuntu-latest`, à chaque pull request et à chaque fusion sur `main` :

| Job                                                                                                            | Vérifications                                                                                                                     |
|----------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| Documentation                                                                                                  | Liens internes des fichiers Markdown (lychee) et validité du modèle C4 (Structurizr)                                              |
| Contrats d'événements                                                                                          | Exemples conformes à leur schéma, compatibilité avec les schémas de la branche cible ([section 8](08-concepts-transverses.md))    |
| Infrastructure                                                                                                 | `docker-compose.yml` valide ; PostgreSQL, Redis et Redpanda passent `healthy` ; Redpanda annonce `localhost:19092` à l'extérieur  |
| Performance (Q14, catalogue)                                                                                   | Passerelle, catalogue et leurs dépendances démarrés ; seuils k6 de Q14 sur la lecture du catalogue ([section 10](10-qualite.md))  |
| Application web                                                                                                | `npm ci`, tests Vitest, construction de l'application ; puis construction de l'image Docker                                       |
| Service Java (un job par service : `gabarit-service`, `passerelle`, `catalogue`, `file-attente`, `analytique`, `reservation`) | `mvn verify` : tests, fonction de fitness ArchUnit, tests d'intégration avec Testcontainers ; puis construction de l'image Docker |

Les tests de la passerelle, du catalogue, de la file d'attente et de l'analytique remplacent Keycloak par un faux serveur ou par des jetons de test. Le job « Performance » démarre, lui, le vrai Keycloak, l'observabilité, la passerelle et le catalogue avec Docker Compose, et attend qu'ils soient prêts : seuls la file d'attente et l'analytique ne sont pas encore démarrées en CI (dette D5).

## 7.5 Cible de production (hypothèse, non déployée)

Cette cible sert de référence pour l'analyse des compromis. Chaque écart avec l'environnement local correspond à une dette du [registre](11-risques-dette.md).

| Élément              | Local                                                      | Cible                                                                      | Dette |
|----------------------|------------------------------------------------------------|----------------------------------------------------------------------------|-------|
| Secrets              | En clair dans `docker-compose.yml`                         | Gestionnaire de secrets, injectés au démarrage                             | D1    |
| Keycloak             | Mode `start-dev`, base H2, realm importé depuis le dépôt   | Mode production, base PostgreSQL                                           | D2    |
| Comptes de test      | Client `ticketrush-tests` et comptes de test dans le realm | Absents du realm de production                                             | D12   |
| Observabilité        | Image tout-en-un sans persistance                          | Composants séparés avec stockage durable                                   | D3    |
| Redpanda             | 1 nœud, sans réplication                                   | 3 nœuds, facteur de réplication 3                                          | D4    |
| Échanges internes    | HTTP sans TLS, Redpanda sans authentification              | mTLS entre services, SASL et ACL par topic sur Redpanda                    | D13   |
| PostgreSQL           | 1 instance, un seul utilisateur pour tous les schémas      | Instance principale et réplique en lecture, un utilisateur par service     | D14   |
| Passerelle           | 1 conteneur                                                | Plusieurs instances sans état derrière un répartiteur de charge (ADR 0008) | —     |
| Services applicatifs | 1 conteneur chacun                                         | Plusieurs instances sans état derrière la passerelle                       | —     |