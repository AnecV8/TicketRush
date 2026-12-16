# 5. Vue des blocs

Diagrammes C4 de conteneurs et de composants : [`docs/c4/workspace.dsl`](../c4/workspace.dsl) (vue `Conteneurs` pour les conteneurs, vue `Composants-file-attente` pour l'intérieur de la file d'attente).

Le découpage en services et ce que possède chacun sont décidés dans l'[ADR 0004](../adr/0004-decoupage-services.md).

## Vue d'ensemble

Quatre services métier derrière une passerelle, qui ne s'appellent jamais entre eux : ils échangent des événements par le bus ([ADR 0015](../adr/0015-communication.md)). Seule la réservation appelle l'extérieur, le prestataire de paiement.

```mermaid
flowchart TB
  U["Acheteur, organisateur"] --> W["Application web<br/>React, nginx"]
  W --> K["Keycloak<br/>identité, jetons"]
  W -->|"/api/..."| G["Passerelle d'API<br/>vérifie le jeton, route"]
  G --> C["Catalogue<br/>PostgreSQL + Redis"]
  G --> F["File d'attente<br/>Redis"]
  G --> R["Réservation<br/>PostgreSQL"]
  G --> A["Analytique<br/>PostgreSQL, SSE"]
  R -->|"HTTP, 2 s au plus"| P["Prestataire de paiement<br/>simulé"]
  C -->|"publie VenteProgrammee"| B[("Redpanda<br/>bus d'événements")]
  F -->|"publie ses événements"| B
  R -->|"publie VenteConfirmee, StockEpuise"| B
  B -->|"VenteProgrammee, StockEpuise"| F
  B -->|"VenteProgrammee"| R
  B -->|"lit tout"| A
```

## Réservation et paiement

Vue `Composants-reservation` du modèle C4. Le service suit l'architecture hexagonale de l'[ADR 0005](../adr/0005-style-architectural.md), vérifiée par un test ArchUnit (`ArchitectureTest`) : le domaine ne dépend de rien, l'application ne dépend que du domaine et de ses ports, et seule l'infrastructure connaît Spring, JDBC, Kafka et HTTP.

Une réservation finit toujours confirmée, annulée ou expirée ([ADR 0014](../adr/0014-saga-paiement.md)) :

```mermaid
stateDiagram-v2
  [*] --> BLOQUEE : réserver (201)
  BLOQUEE --> PAIEMENT_EN_COURS : payer
  PAIEMENT_EN_COURS --> CONFIRMEE : accepté (200), billets émis
  PAIEMENT_EN_COURS --> ANNULEE : refusé (402), places libérées
  PAIEMENT_EN_COURS --> BLOQUEE : prestataire en panne (503), places gardées
  BLOQUEE --> EXPIREE : 5 min sans paiement
  PAIEMENT_EN_COURS --> EXPIREE : 5 min + 2 min de grâce
  CONFIRMEE --> [*]
  ANNULEE --> [*]
  EXPIREE --> [*]
```

| Bloc | Paquet | Rôle |
|---|---|---|
| Domaine | `reservation.domaine` | Agrégat `Reservation` et sa machine à états (bloquée, paiement en cours, confirmée, annulée, expirée), règles : 1 à 4 places, une seule vente, blocage de 5 min |
| Cas d'utilisation | `reservation.application` | Ouvrir la vente, réserver, payer (la saga), expirer, consulter ; ports `Stock`, `Reservations`, `BoiteEnvoi`, `PrestatairePaiement` |
| Persistance | `infrastructure.persistance` | Blocage des places par mise à jour conditionnelle et billets ([ADR 0013](../adr/0013-coherence-stock.md)) ; réservations avec verrou optimiste |
| Paiement | `infrastructure.paiement` | Couche anticorruption vers le prestataire : délais, disjoncteur, clé d'idempotence ([ADR 0014](../adr/0014-saga-paiement.md)) |
| Événements | `infrastructure.evenements` | Écoute de `VenteProgrammee`, boîte d'envoi et relais vers `reservation.evenements` |
| Web et sécurité | `infrastructure.web`, `infrastructure.securite` | API `/api/reservations`, rôle acheteur, vérification du jeton d'admission |
| Planification | `infrastructure.planification` | Passage d'expiration toutes les 5 s |
