# 5. Vue des blocs

Diagrammes C4 de conteneurs et de composants : [`docs/c4/workspace.dsl`](../c4/workspace.dsl) (vue `Conteneurs` pour les conteneurs, vue `Composants-file-attente` pour l'intérieur de la file d'attente).

Le découpage en services et ce que possède chacun sont décidés dans l'[ADR 0004](../adr/0004-decoupage-services.md).
## Réservation et paiement

Vue `Composants-reservation` du modèle C4. Le service suit l'architecture hexagonale de l'[ADR 0005](../adr/0005-style-architectural.md), vérifiée par un test ArchUnit (`ArchitectureTest`) : le domaine ne dépend de rien, l'application ne dépend que du domaine et de ses ports, et seule l'infrastructure connaît Spring, JDBC, Kafka et HTTP.

| Bloc | Paquet | Rôle |
|---|---|---|
| Domaine | `reservation.domaine` | Agrégat `Reservation` et sa machine à états (bloquée, paiement en cours, confirmée, annulée, expirée), règles : 1 à 4 places, une seule vente, blocage de 5 min |
| Cas d'utilisation | `reservation.application` | Ouvrir la vente, réserver, payer (la saga), expirer, consulter ; ports `Stock`, `Reservations`, `BoiteEnvoi`, `PrestatairePaiement` |
| Persistance | `infrastructure.persistance` | Blocage des places par mise à jour conditionnelle et billets ([ADR 0013](../adr/0013-coherence-stock.md)) ; réservations avec verrou optimiste |
| Paiement | `infrastructure.paiement` | Couche anticorruption vers le prestataire : délais, disjoncteur, clé d'idempotence ([ADR 0014](../adr/0014-saga-paiement.md)) |
| Événements | `infrastructure.evenements` | Écoute de `VenteProgrammee`, boîte d'envoi et relais vers `reservation.evenements` |
| Web et sécurité | `infrastructure.web`, `infrastructure.securite` | API `/api/reservations`, rôle acheteur, vérification du jeton d'admission |
| Planification | `infrastructure.planification` | Passage d'expiration toutes les 5 s |
