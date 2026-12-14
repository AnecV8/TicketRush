# 6. Vue d'exécution

## Scénario : réservation et paiement d'une place
## Scénario : entrée dans la file d'attente et admission
## Scénario : panne du prestataire de paiement pendant la vente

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
