# 6. Vue d'exécution

## Scénario : réservation et paiement d'une place

L'acheteur, admis par la file, bloque une place puis la paie ([ADR 0013](../adr/0013-coherence-stock.md), [ADR 0014](../adr/0014-saga-paiement.md)).

```mermaid
sequenceDiagram
  actor A as Acheteur
  participant G as Passerelle
  participant R as Réservation
  participant DB as PostgreSQL (schéma reservation)
  participant P as Prestataire de paiement
  participant K as Redpanda

  A->>G: POST /api/reservations (jeton d'accès + jeton d'admission)
  G->>G: vérifie les deux jetons
  G->>R: transmet
  R->>R: revérifie les jetons, vente du jeton = vente demandée
  R->>DB: UPDATE conditionnel : places LIBRE → BLOQUEE (une transaction)
  alt toutes les places obtenues
    R-->>A: 201, places bloquées 5 min
  else une place déjà prise
    R-->>A: 409, rien n'est bloqué
  end
  A->>G: POST /api/reservations/{id}/paiement
  G->>R: transmet
  R->>DB: transaction 1 : BLOQUEE → PAIEMENT_EN_COURS
  R->>P: débit, Idempotency-Key = réservation (hors transaction, 2 s max)
  P-->>R: ACCEPTE
  R->>DB: transaction 2 : places VENDUE, billets, VenteConfirmee dans la boîte d'envoi
  R-->>A: 200, réservation confirmée
  R->>K: le relais publie VenteConfirmee (et StockEpuise à la dernière place)
```

## Scénario : entrée dans la file d'attente et admission

Un acheteur connecté entre dans la file d'une vente ouverte, attend son tour, puis reçoit son jeton d'admission ([Q4](10-qualite.md#q4--absorption-du-pic-par-la-file-dattente), [Q12](10-qualite.md#q12--équité-de-ladmission), [Q13](10-qualite.md#q13--robots-et-rejeu-de-jetons)). La file connaît la vente et son heure d'ouverture par l'événement `VenteProgrammee` du catalogue ([ADR 0010](../adr/0010-file-attente.md)).

```mermaid
sequenceDiagram
    autonumber
    participant A as Acheteur (application web)
    participant K as Keycloak
    participant P as Passerelle
    participant F as File d'attente
    participant R as Redis
    participant E as Redpanda
    A->>K: connexion (code d'autorisation avec PKCE)
    K-->>A: jeton d'accès
    A->>P: POST /api/file-attente/ventes/{id}/entree
    Note over P: vérifie le jeton d'accès
    P->>F: requête transmise
    F->>R: numéro d'arrivée (INCR), ajout si absent (ZADD NX)
    F-)E: AcheteurEntreDansLaFile (rang)
    F-->>A: position et attente estimée
    loop régulièrement, en attendant
        A->>P: GET /api/file-attente/ventes/{id}/position
        P->>F: requête transmise
        F->>R: position (ZRANK)
        F-->>A: position et attente estimée
    end
    loop chaque seconde : tour d'admission
        F->>R: prend le verrou de la vente, lit les N premiers
        Note over F: signe un jeton d'admission (ES256, 10 min)
        F->>R: enregistre le jeton, puis retire l'acheteur de la file
        F-)E: AcheteurAdmis (rang)
    end
    A->>P: GET /api/file-attente/ventes/{id}/position
    P->>F: requête transmise
    F-->>A: jeton d'admission
    A->>P: POST /api/reservations/... avec l'en-tête Jeton-Admission
    Note over P: vérifie signature, expiration et compte
    Note over P: suite : scénario de réservation et paiement
```

1. L'application web obtient un jeton d'accès auprès de Keycloak ([ADR 0012](../adr/0012-frontend-meme-origine.md)). La passerelle le vérifie à chaque appel avec la clé publique de Keycloak, sans l'appeler ([ADR 0006](../adr/0006-securite-oidc-jetons-signes.md)). Le compte est le `sub` du jeton, jamais un paramètre de la requête.
2. À l'entrée, le rang est le numéro d'arrivée, donné par un compteur Redis : deux acheteurs à 100 ms d'écart gardent leur ordre (Q12). Le compte n'est ajouté que s'il n'est pas déjà dans la file : une deuxième entrée renvoie la même position et publie `EntreeEnDoubleRamenee` (Q13). Un acheteur arrivé dans les 15 minutes avant l'ouverture reçoit un rang tiré au sort : arriver le premier ne sert à rien, ce qui retire l'avantage des robots. Il ne voit sa position qu'à l'ouverture. Trop tôt, l'entrée est refusée (409) ; vente inconnue, 404.
3. La position se lit en une commande Redis, en mémoire, ce qui tient le pic (Q4). L'attente affichée vaut position / N secondes, avec N = 50 par défaut.
4. Chaque seconde, une seule instance de la file admet les N premiers de chaque vente ouverte, grâce à un verrou Redis tenu pendant tout le tour. Le jeton est enregistré avant que l'acheteur soit retiré de la file : il n'est jamais ni dans la file ni admis. Les événements partent par un fil séparé : ni l'acheteur ni le tour n'attendent Redpanda.
5. L'acheteur reçoit son jeton d'admission à sa consultation suivante. Il le présente avec chaque demande de réservation pendant 10 minutes. La passerelle refuse tôt un jeton falsifié, expiré ou d'un autre compte (Q13) ; la réservation le vérifie à nouveau et contrôle la vente ([ADR 0006](../adr/0006-securite-oidc-jetons-signes.md)).

Mesures du 12/12/2026 sur un poste : 0 inversion entre l'ordre d'arrivée et l'ordre d'admission sur 6 000 arrivées (Q12) ; 8 000 arrivées par minute tenues, la passerelle saturant au-delà (Q4 non atteint, voir [section 10](10-qualite.md#q4--absorption-du-pic-par-la-file-dattente)).

## Scénario : panne du prestataire de paiement pendant la vente

Le comité arrête le prestataire (`docker compose stop paiement-simule`) pendant une vente (Q3).

```mermaid
sequenceDiagram
  actor A as Acheteur
  participant R as Réservation
  participant DB as PostgreSQL
  participant P as Prestataire (arrêté)

  A->>R: POST /paiement
  R->>DB: BLOQUEE → PAIEMENT_EN_COURS
  R-xP: débit : connexion refusée ou délai de 2 s dépassé
  R->>DB: PAIEMENT_EN_COURS → BLOQUEE (places toujours à l'acheteur)
  R-->>A: 503, réessayez avant l'expiration
  Note over R,P: après 5 échecs, le disjoncteur s'ouvre : réponse 503 immédiate, sans appeler le prestataire
  Note over R,DB: toutes les 5 s, les réservations expirées sont libérées : les places reviennent en vente
  Note over A,R: la file d'attente, le catalogue et l'analytique continuent de fonctionner
```

## Scénario : panne d'un service et alerte

Le comité arrête un service pendant la vente ([Q8](10-qualite.md#q8--diagnostic-dune-panne)). Exemple mesuré le 14/12/2026 : le catalogue arrêté par `docker kill` pendant que des acheteurs lisent le catalogue et consultent leur position dans la file d'attente.

```mermaid
sequenceDiagram
    autonumber
    participant A as Acheteur
    participant P as Passerelle
    participant C as Catalogue (arrêté)
    participant F as File d'attente
    participant O as Observabilité (Prometheus, Tempo, Loki)
    participant G as Grafana
    Note over C: docker kill (T0)
    A->>P: GET /api/catalogue/spectacles
    P-xC: connexion, sans réponse
    Note over P: délai de connexion de 2 s dépassé
    P-->>A: 502 en 2 s
    P->>O: métrique 5xx de la route, trace en erreur, journal WARN
    A->>P: GET /api/file-attente/ventes/{id}/position
    P->>F: requête transmise
    F-->>P: réponse
    P-->>A: réponse en moins de 0,1 s
    Note over C,O: le catalogue n'envoie plus de métriques
    loop toutes les 10 s
        G->>O: évalue les règles d'alerte
    end
    Note over G: T0 + 43 s, Service muet nomme catalogue
    Note over G: T0 + 49 s, alerte 5xx déclenchée sur catalogue
```

1. La passerelle n'attend pas plus de 2 s la connexion au catalogue, puis répond 502 ([ADR 0008](../adr/0008-technologie-passerelle.md)). Ses fils se libèrent : la file d'attente continue de répondre. Sans ce délai, toute l'API se bloquait ([post-mortem](../post-mortem/2026-12-13-panne-catalogue.md)).
2. Pour chaque appel en échec, la passerelle envoie en OTLP une métrique avec la route et le code 502, une trace dont l'appel au catalogue échoue (`HttpConnectTimeoutException`) et un journal « Service en aval injoignable » qui porte le `trace_id` ([section 8](08-concepts-transverses.md#observabilité)).
3. Grafana évalue les règles toutes les 10 s ([alertes](08-concepts-transverses.md#alertes)). L'alerte sur les 5xx tire le nom du service de la route (`/api/catalogue/**` donne `catalogue`) : en attente à 29 s, déclenchée à 49 s. « Service muet » nomme le catalogue à 43 s, faute de métriques depuis 30 s.
4. L'exploitant part de l'alerte et ouvre le tableau de bord « TicketRush — vente en direct ». Les 502 y apparaissent sous « catalogue, via la passerelle », et le panneau des journaux montre les avertissements de la passerelle. Un clic sur le `trace_id` ouvre la trace dans Tempo.
5. Au redémarrage du catalogue, les dernières 502 arrivent 21 s plus tard, le temps qu'il démarre. « Service muet » s'éteint en 31 s, l'alerte sur les 5xx en 1 min 28 s.
