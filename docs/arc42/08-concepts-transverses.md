# 8. Concepts transverses

Règles communes à tous les services, quel que soit le module ou le langage.

## Observabilité

Les services sont instrumentés avec OpenTelemetry et envoient traces, métriques et journaux en OTLP vers le conteneur `observabilite` ([ADR 0002](../adr/0002-stack-observabilite.md)).

### Configuration

Chaque service est configuré uniquement par les variables d'environnement standard d'OpenTelemetry, sans adresse écrite dans le code :

| Variable                      | Valeur locale                                          | Rôle                                                                        |
|-------------------------------|--------------------------------------------------------|-----------------------------------------------------------------------------|
| `OTEL_SERVICE_NAME`           | Nom du module en kebab-case, par exemple `reservation` | Identifie le service dans Grafana                                           |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | `http://observabilite:4317`                            | Adresse du collecteur (voir la [vue de déploiement](07-vue-deploiement.md)) |
| `OTEL_EXPORTER_OTLP_PROTOCOL` | `grpc`                                                 | Protocole d'envoi                                                           |
| `OTEL_RESOURCE_ATTRIBUTES`    | `deployment.environment.name=local`                    | Distingue local, CI et test de charge                                       |
| `OTEL_TRACES_SAMPLER`         | `parentbased_traceidratio`                             | Respecte la décision du service appelant                                    |
| `OTEL_TRACES_SAMPLER_ARG`     | `1.0` en local, `0.1` pendant le test de charge        | Part des traces conservées                                                  |
| `OTEL_METRIC_EXPORT_INTERVAL` | `10000` (10 s, au lieu de 60 s par défaut)             | Fréquence d'envoi des métriques : une panne visible en moins d'1 min (Q8)   |

L'échantillonnage à 10 % pendant le test de charge évite de saturer le conteneur d'observabilité avec 50 000 acheteurs virtuels. Les métriques, elles, ne sont pas échantillonnées : les SLO restent exacts.

### Traces

- Le contexte de trace est propagé au format W3C Trace Context (en-tête `traceparent`).
- Entre services HTTP, l'en-tête est transmis tel quel.
- Dans Redpanda, `traceparent` est copié dans les en-têtes du message. Le consommateur reprend la trace là où le producteur l'a laissée : une réservation reste visible de bout en bout, même quand elle passe par le bus.
- Un message écrit d'abord dans une table d'outbox garde son `traceparent` avec lui, pour que la trace ne soit pas coupée par le relais.

### Métriques

- Les métriques HTTP suivent les conventions sémantiques d'OpenTelemetry (par exemple `http.server.request.duration`) : le SDK les produit sans code supplémentaire.
- Les métriques métier sont préfixées par `ticketrush.`, en minuscules, séparées par des points, par exemple `ticketrush.reservations.confirmed`. Dans Prometheus, les points deviennent des soulignés et les compteurs prennent le suffixe `_total` : `ticketrush_reservations_confirmed_total`.
- Aucun identifiant d'utilisateur, de place ou de réservation n'est utilisé comme attribut de métrique : chaque valeur distincte crée une nouvelle série, et 50 000 acheteurs feraient tomber Prometheus. Ces identifiants vont dans les traces et les journaux.

### Journaux

- Les journaux sont structurés (une entrée = un objet avec des champs), envoyés en OTLP et écrits aussi sur la sortie standard pour `docker compose logs`.
- Chaque entrée porte le `trace_id` et le `span_id` courants : depuis une trace dans Grafana, on retrouve ses journaux, et inversement.
- Niveaux : `ERROR` quand une action échoue et demande une intervention, `WARN` quand le service se rétablit seul (nouvel essai, valeur par défaut), `INFO` pour les étapes métier, `DEBUG` désactivé par défaut.
- Aucun secret, mot de passe, jeton ou donnée de paiement n'apparaît dans un journal, une trace ou un attribut.

### Tableaux de bord

Les tableaux de bord Grafana sont versionnés dans le dépôt et chargés au démarrage : ils survivent à la perte des données d'observabilité (dette D3 du [registre](11-risques-dette.md)).

- Ils sont rangés en JSON dans [`observabilite/grafana/tableaux-de-bord/`](../../observabilite/grafana/tableaux-de-bord/), et Grafana les montre dans le dossier « TicketRush ».
- On les modifie dans le fichier JSON, jamais dans Grafana, qui n'enregistre pas les changements faits à l'écran. Grafana relit le fichier en quelques secondes, sans redémarrage.
- « TicketRush — vente en direct » sert à Q8 : trafic, erreurs 5xx et latence p95 par service, refus de sécurité par motif, événements publiés, mémoire et connexions PostgreSQL, et journaux d'erreur de tous les services. Une panne du catalogue y est signalée en 25 s par l'alerte « Service muet », affichée sur le panneau « Requêtes par seconde, par service » (voir [Alertes](#alertes)). Sa rangée « Analytique » suit Q6 et Q9 : délai p95 entre une vente et son affichage, événements écartés par motif et ventes comptées par seconde.
- Un nouveau service y apparaît sans changer le tableau : les panneaux sont rangés par `service.name`. Les métriques propres à un module (`ticketrush.*`) y sont ajoutées par son responsable.

### SLO et budgets d'erreur

Les SLO traduisent les scénarios de la [section 10](10-qualite.md) en objectifs que Grafana suit en continu, avec les métriques que les services envoient déjà. Ils se mesurent à la passerelle, où passe chaque requête de l'API, et dans l'analytique pour Q6.

La fenêtre est d'une heure, la durée d'une mise en vente : l'observabilité locale perd tout quand son conteneur est recréé (dette D3). En production, on prendrait 28 jours glissants, avec les mêmes requêtes.

| SLO                            | Scénario                | Indicateur                                                    | Objectif sur 1 h | Budget d'erreur sur 1 h |
|--------------------------------|-------------------------|---------------------------------------------------------------|------------------|-------------------------|
| Disponibilité de la passerelle | Q2, Q4, Q14             | Part des requêtes `/api/**` sans erreur 5xx                   | 99 %             | 1 % des requêtes        |
| Latence de la passerelle       | Q2                      | Part des requêtes `/api/**` servies en moins de 1 s           | 95 %             | 5 % des requêtes        |
| Fraîcheur de l'analytique      | Q6 (ADR 0007, §5)       | Part des ventes comptées moins de 4 s après leur confirmation | 95 %             | 5 % des ventes          |

```promql
# Disponibilité : part des requêtes sans 5xx (objectif 0,99)
1 - (sum(increase(http_server_request_duration_seconds_count{job="passerelle", http_route=~"/api/.*", http_response_status_code=~"5.."}[1h])) or vector(0))
  / sum(increase(http_server_request_duration_seconds_count{job="passerelle", http_route=~"/api/.*"}[1h]))

# Latence : part des requêtes servies en moins de 1 s (objectif 0,95)
sum(increase(http_server_request_duration_seconds_bucket{job="passerelle", http_route=~"/api/.*", le="1"}[1h]))
  / sum(increase(http_server_request_duration_seconds_count{job="passerelle", http_route=~"/api/.*"}[1h]))

# Fraîcheur : part des ventes comptées en moins de 4 s (objectif 0,95)
sum(increase(ticketrush_analytique_vente_delai_seconds_bucket{job="analytique", le="4"}[1h]))
  / sum(increase(ticketrush_analytique_vente_delai_seconds_count{job="analytique"}[1h]))
```

- Le budget restant est `1 - (1 - indicateur) / (1 - objectif)` : à 0, l'heure a connu autant d'échecs que l'objectif en permet.
- Le taux de consommation est la part d'échecs divisée par le budget : à 1, le budget est épuisé juste à la fin de l'heure ; à 10, en 6 minutes.
- Les seuils propres à la file d'attente (Q4 : 2 s) et au catalogue (Q14 : 300 ms) ne tombent pas sur un seau de l'histogramme HTTP (…, 0,25, 0,5, 1, 2,5 s) : on lit leur p95 sur le panneau « Latence p95, par service », et ils restent vérifiés par les seuils k6 du test de charge.
- La passerelle ne mesure une requête qu'à partir du moment où un de ses fils la prend en charge : quand tous ses fils sont occupés, l'attente des requêtes suivantes n'est comptée nulle part. Au rejeu de la panne de Q8, la passerelle comptait 97,0 % de requêtes servies en moins de 1 s, le client 94,3 % ([post-mortem](../post-mortem/2026-12-13-panne-catalogue.md)). La latence vue par le client reste mesurée par les seuils k6.
- Quand le budget d'une mise en vente est épuisé : on ne fusionne plus que des corrections jusqu'à ce qu'il se reconstitue, l'incident fait l'objet d'un [post-mortem](../post-mortem/README.md) et sa cause passe en tête du travail suivant.

### Alertes

Les règles sont versionnées dans [`observabilite/grafana/alertes.yaml`](../../observabilite/grafana/alertes.yaml) et chargées au démarrage dans le dossier « TicketRush » de Grafana (Alerting, Alert rules), comme les tableaux de bord. Grafana les évalue toutes les 10 s.

| Alerte                                              | Se déclenche quand                                                                      | SLO           | Panneau qui l'affiche                       |
|-----------------------------------------------------|-----------------------------------------------------------------------------------------|---------------|---------------------------------------------|
| Service muet depuis plus de 30 s                    | Un service n'a envoyé aucune métrique depuis 30 s (trois envois manqués)                | Disponibilité | Requêtes par seconde, par service           |
| Erreurs serveur au-dessus du SLO, par service       | Plus de 1 % de 5xx sur 1 min pour une route de la passerelle, pendant 20 s              | Disponibilité | Erreurs serveur (5xx), par service          |
| Budget d'erreur de la passerelle consommé trop vite | Taux de consommation supérieur à 10, sur 5 min et sur 1 min                             | Disponibilité | Erreurs serveur (passerelle)                |
| Latence p95 de la passerelle au-dessus de 1 s       | p95 sur 5 min au-dessus de 1 s pour une route, pendant 1 min                            | Latence       | Latence p95, par service                    |
| Délai p95 de l'analytique au-dessus de 4 s          | p95 sur 1 min au-dessus de 4 s, pendant 30 s                                            | Fraîcheur     | Délai entre une vente et son affichage, p95 |
| Application web injoignable                         | L'application web a répondu dans les 10 dernières minutes, mais plus en 2xx depuis 20 s | Disponibilité | — (alerte seule)                            |
| Composant d'infrastructure muet depuis plus de 30 s | PostgreSQL, Redis ou Redpanda n'a pas répondu au collecteur depuis 30 s                 | Disponibilité | — (alerte seule)                            |
| Prestataire de paiement muet depuis plus de 30 s    | `paiement-simule` n'a pas répondu au collecteur depuis 30 s                             | Disponibilité | — (alerte seule)                            |

- Chaque alerte nomme le service en cause dans son label `service` : la route de la passerelle (`/api/catalogue/**` donne `catalogue`), ou le `service.name` du service muet. Elle apparaît aussi en annotation sur son panneau du tableau de bord « TicketRush — vente en direct ».
- « Service muet » existe pour Q8 : il nomme un service arrêté même quand aucune requête ne lui parvient. Avant le délai de connexion de 2 s de la passerelle, un appel à un service arrêté attendait environ 50 s sa 502, et l'alerte sur les 5xx n'arrivait qu'au bout de 55 à 77 s. Depuis, les deux alertes nomment le service en moins d'une minute : « Service muet » à 43 s, 5xx à 49 s ([mesure de Q8](10-qualite.md#q8--diagnostic-dune-panne)). Le [post-mortem](../post-mortem/2026-12-13-panne-catalogue.md) explique cette attente et sa correction.
- Un service arrêté volontairement reste signalé muet pendant 30 min, la durée sur laquelle la requête cherche son dernier envoi.
- Toutes les alertes partent par courriel, au déclenchement puis à la résolution, vers une boîte de réception locale ([Mailpit](https://mailpit.axllent.org/), service `courriel`, lue sur `http://localhost:8025`) : ni compte ni réseau, rien ne sort du poste, ce qui permet de montrer l'alerte pendant la soutenance. Le point de contact « Équipe TicketRush » et la politique d'envoi sont à la fin du fichier des alertes. Mesuré le 14/12/2026 sur une copie : catalogue arrêté par `docker kill`, courriel « Service muet » reçu 30 s plus tard ; application web arrêtée, courriel reçu 27 s plus tard.
- L'application web (nginx) n'envoie aucune métrique : le collecteur l'interroge toutes les 10 s (récepteur `httpcheck`, ajouté dans [`observabilite/otelcol-config.yaml`](../../observabilite/otelcol-config.yaml), copie de la configuration de l'image). L'alerte ne part que si l'application a répondu dans les 10 dernières minutes : au démarrage, Grafana est prêt avant elle, et la sonde échoue sans que rien ne soit en panne.
- PostgreSQL, Redis et Redpanda n'envoient rien non plus : le collecteur les interroge toutes les 10 s (récepteurs `postgresql` et `redis`, sonde HTTP de l'API d'administration de Redpanda), et « Composant d'infrastructure muet » nomme celui qui ne répond plus. Sans elle, PostgreSQL arrêté n'était nommé par aucune alerte : les services qui en dépendent restent `healthy`, et l'alerte sur les 5xx du catalogue n'arrivait qu'après 73 s. Mesuré le 14/12/2026 sur une copie (`docker compose stop`) : courriel reçu 46 s après l'arrêt de PostgreSQL, 36 s pour Redis, 31 s pour Redpanda, et « [RESOLVED] » environ 1 min après leur redémarrage. Les courriels sont regroupés par alerte et par service : chacun nomme son composant.
- Le prestataire de paiement simulé n'envoie rien non plus : le collecteur interroge `/sante` toutes les 10 s. Son alerte est à part, parce que son arrêt empêche de payer mais pas de réserver (Q3, [ADR 0014](../adr/0014-saga-paiement.md)). Mesuré le 15/12/2026 sur une copie (`docker compose stop`) : courriel 37 s après l'arrêt, aucun courriel après un démarrage à froid.
- Que faire quand une alerte arrive : [runbook](../runbook.md), une procédure par alerte.
- Comme pour les tableaux de bord, on modifie le fichier, jamais Grafana, qui refuse de modifier une règle chargée ainsi. Grafana ne relit ce fichier qu'au redémarrage : `docker compose restart observabilite`, qui garde les données.

## Événements

Les services échangent des événements par Redpanda ([ADR 0001](../adr/0001-broker-evenements.md)).

### Nommage

- Un événement décrit un fait passé, au passé, dans le langage du domaine (voir le glossaire) : `PlaceReservee`, `PaiementEchoue`.
- Un topic par contexte, nommé `<contexte>.evenements`, par exemple `reservation.evenements`.
- La clé du message est l'identifiant de l'agrégat concerné : tous les événements d'un même agrégat arrivent dans la même partition, donc dans l'ordre.
- Chaque topic a 3 partitions. Il est créé au démarrage de la pile par le conteneur `topics` ([section 7](07-vue-deploiement.md)), avant les services : un consommateur qui s'abonne à un topic absent le fait créer par Redpanda avec 1 seule partition, et ne voit les deux autres qu'au rafraîchissement de ses métadonnées, 5 min plus tard par défaut. Un nouveau topic s'ajoute à la liste de ce conteneur, dans [`docker-compose.yml`](../../docker-compose.yml).

### Enveloppe

Tous les événements ont la même enveloppe JSON, inspirée de CloudEvents :

```json
{
  "id": "0d6f3c1e-7b8a-4c51-9a3e-2f1b6d4e8c90",
  "type": "PlaceReservee",
  "version": 1,
  "source": "reservation",
  "time": "2026-11-24T18:00:00.123Z",
  "data": { }
}
```

| Champ     | Contenu                                                        |
|-----------|----------------------------------------------------------------|
| `id`      | UUID unique de l'événement, utilisé pour éliminer les doublons |
| `type`    | Nom de l'événement                                             |
| `version` | Version du schéma de `data`, entier commençant à 1             |
| `source`  | Service émetteur, identique à `OTEL_SERVICE_NAME`              |
| `time`    | Moment du fait métier, en UTC                                  |
| `data`    | Contenu propre à l'événement                                   |

### Évolution des schémas

- Un schéma n'évolue qu'en ajoutant des champs optionnels : les consommateurs existants continuent de fonctionner.
- Un consommateur ignore les champs qu'il ne connaît pas.
- Supprimer, renommer ou changer le type d'un champ est un changement incompatible : il passe par une nouvelle `version`, et l'ancienne reste publiée tant qu'un consommateur l'utilise.

Ces règles sont vérifiées automatiquement par une fonction de fitness sur la compatibilité des contrats : les schémas sont versionnés dans [`contrats/`](../../contrats/README.md), et le job CI « Contrats d'événements » refuse toute modification incompatible d'un schéma déjà présent sur `main`.

## Configuration et conventions communes

- Toute configuration passe par des variables d'environnement : le même code tourne en local, en CI et en test de charge. Les valeurs locales sont dans `docker-compose.yml`, les secrets en sortiront (dette D1).
- Les dates et heures sont stockées et échangées en UTC, au format ISO 8601 (`2026-11-24T18:00:00.123Z`). La conversion en heure locale ne se fait qu'à l'affichage.
- Les identifiants exposés hors d'un service sont des UUID : ils peuvent être créés sans consulter la base, et ne révèlent ni volume ni ordre.
- Les noms de services, de topics et de métriques sont en minuscules, sans accent.

## Sécurité

Les décisions sont dans l'[ADR 0006](../adr/0006-securite-oidc-jetons-signes.md) ; cette rubrique dit ce que chaque service applique. Aucun service ne fait confiance à une requête parce qu'elle vient du réseau interne : la passerelle vérifie, puis chaque service vérifie à nouveau.

### Jetons

| Jeton             | Émis par                                                 | Signature                                   | Durée  | Vérifié par                                                    |
|-------------------|----------------------------------------------------------|---------------------------------------------|--------|----------------------------------------------------------------|
| Jeton d'accès     | Keycloak, realm `ticketrush`                             | RS256, clés publiques lues par JWKS         | 5 min  | La passerelle, puis chaque service                             |
| Jeton d'admission | File d'attente ([ADR 0010](../adr/0010-file-attente.md)) | ES256, clé privée détenue par la file seule | 10 min | La passerelle (en-tête `Jeton-Admission`), puis la réservation |

- L'application web se connecte par le flux code d'autorisation avec PKCE (client `ticketrush-web`) : elle ne voit jamais le mot de passe.
- Le compte d'un acheteur ou d'un organisateur est le `sub` du jeton d'accès, un UUID pseudonyme. C'est lui qui circule dans les événements (par exemple `compteId`), jamais le nom ni l'e-mail.
- Le jeton d'admission porte le même `sub` que le jeton d'accès : un jeton émis pour un autre compte est refusé.

### Règles pour chaque service

- Le service est un serveur de ressources OAuth2 (Spring Security) : il vérifie la signature, l'expiration, l'émetteur et l'audience `ticketrush-api` du jeton transmis par la passerelle.
- Les rôles du realm (`realm_access.roles`) deviennent des autorités `ROLE_acheteur` et `ROLE_organisateur`, et chaque opération exige son rôle.
- Les sondes `/actuator/health/**` sont les seules routes ouvertes sans jeton dans un service, avec la lecture du catalogue.
- Une ressource qui appartient à un autre compte répond 404, comme une ressource inconnue : le service ne dit pas qu'elle existe. C'est le cas du tableau de bord d'un spectacle, réservé à son organisateur ([ADR 0007](../adr/0007-traitement-flux-analytique.md)).
- Un jeton, un mot de passe ou une clé n'apparaît jamais dans un journal, une trace ou un attribut (voir [Journaux](#journaux)).

| Route                                      | Accès                                                                  |
|--------------------------------------------|------------------------------------------------------------------------|
| `GET /api/catalogue/**`                    | Public                                                                 |
| `POST /api/catalogue/spectacles`           | Rôle `organisateur`                                                    |
| `/api/file-attente/**`                     | Rôle `acheteur`                                                        |
| `/api/reservations/**`, sauf `GET`         | Jeton d'accès et jeton d'admission valides, vérifiés par la passerelle |
| `GET /api/analytique/spectacles/{id}/flux` | Rôle `organisateur`, et organisateur de ce spectacle (404 sinon)       |

La réservation vérifie à nouveau les deux jetons et le rôle `acheteur` pour réserver et pour payer. Au moment de réserver, elle vérifie aussi que le jeton d'admission a été émis pour la vente demandée, sinon elle répond 403 (ADR 0006, §3).

### Refus

- La passerelle répond 401 sans jeton d'accès valide, et 403 quand le jeton d'admission manque ou est invalide. Dans les deux cas, la requête n'atteint pas le service (Q5, Q13).
- Chaque refus est journalisé en `WARN` (motif et chemin) et compté dans la métrique `ticketrush.securite.refus`, avec le motif comme seul attribut : `absent`, `expire`, `signature`, `audience`, `autre` pour le jeton d'accès, et `admission_absente`, `admission_illisible`, `admission_signature`, `admission_emetteur`, `admission_expiree`, `admission_autre_compte` pour le jeton d'admission.
- Le tableau de bord « TicketRush — vente en direct » montre les refus par motif : une hausse soudaine signale une attaque (Q13).

### Écarts assumés en local

Ces raccourcis ne valent que pour le poste local, la CI et le test de charge. Ils sont inscrits au [registre de la dette](11-risques-dette.md) :

| Écart                                                                                    | Dette |
|------------------------------------------------------------------------------------------|-------|
| Mots de passe en clair dans `docker-compose.yml`                                         | D1    |
| Client `ticketrush-tests` avec connexion par mot de passe, comptes de test dans le realm | D12   |
| HTTP sans TLS entre conteneurs, Redpanda sans authentification                           | D13   |
| Clé de test du jeton d'admission versionnée dans le dépôt                                | D16   |

La clé qui signe les jetons du test de charge est générée sur le poste et n'est jamais versionnée. Keycloak ne la reçoit qu'avec `docker-compose.charge.yml` ([load-tests](../../load-tests/README.md)) : avec le Compose normal, un jeton signé par elle est refusé.

La création de nombreux comptes par un même robot n'est pas couverte par ces règles : c'est le risque R14 du [registre](11-risques-dette.md) (remarque de Q13, [section 10](10-qualite.md)).

## Idempotence et gestion des erreurs

### Consommation des événements

Un consommateur valide son offset seulement après avoir traité le message : si le service tombe entre les deux, le message est relu au redémarrage. La livraison est donc « au moins une fois », et un même événement peut arriver deux fois.

Tout consommateur doit être idempotent : il garde la trace des `id` déjà traités et ignore un événement déjà vu. Traiter deux fois `PlaceReservee` ne doit ni compter deux réservations ni fausser l'analytique.