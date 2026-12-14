# 9. Décisions d'architecture

Les ADR sont dans [`docs/adr/`](../adr), un fichier par décision, jamais modifiés une fois acceptés. Chaque ADR donne son statut, son contexte, la décision, les alternatives écartées et ses conséquences ; le modèle est [`0000-template.md`](../adr/0000-template.md).

## Liste des décisions

Les scénarios sont ceux de la [section 10](10-qualite.md) que l'ADR cite pour justifier son choix.

| ADR                                                | Décision                                                                                                    | Rédactrice | Scénarios cités                       |
|----------------------------------------------------|-------------------------------------------------------------------------------------------------------------|------------|---------------------------------------|
| [0001](../adr/0001-broker-evenements.md)           | Redpanda comme bus d'événements                                                                             | Mariam     | Q3, Q7, Q8                            |
| [0002](../adr/0002-stack-observabilite.md)         | OpenTelemetry et l'image grafana/otel-lgtm pour l'observabilité                                             | Mariam     | Q7, Q8                                |
| [0003](../adr/0003-stack-technique.md)             | Java Spring Boot pour les services, React pour le frontend                                                  | Mariam     | Q2, Q5, Q7, Q8, Q10, Q11              |
| [0004](../adr/0004-decoupage-services.md)          | Un service par contexte délimité                                                                            | Mariam     | Q1, Q2, Q3, Q4, Q7, Q8, Q9, Q10       |
| [0005](../adr/0005-style-architectural.md)         | Services événementiels en nombre réduit, hexagonaux à l'intérieur                                           | Basma      | Q1, Q2, Q3, Q4, Q7, Q8, Q10, Q12, Q14 |
| [0006](../adr/0006-securite-oidc-jetons-signes.md) | Sécurité : OpenID Connect avec Keycloak, jetons signés vérifiés à la passerelle et dans chaque service      | Basma      | Q2, Q4, Q5, Q7, Q12, Q13              |
| [0007](../adr/0007-traitement-flux-analytique.md)  | Traitement de flux : consommateur Spring Kafka idempotent, agrégats dans PostgreSQL, tableau de bord en SSE | Mariam     | Q2, Q6, Q8, Q9, Q10                   |
| [0008](../adr/0008-technologie-passerelle.md)      | Passerelle d'API avec Spring Cloud Gateway en version servlet                                               | Basma      | Q4, Q5, Q8, Q12, Q13                  |
| [0009](../adr/0009-boite-envoi-catalogue.md)       | Publier VenteProgrammee par une boîte d'envoi (outbox)                                                      | Basma      | Q4, Q8                                |
| [0010](../adr/0010-file-attente.md)                | File d'attente dans Redis, tirage au sort avant l'ouverture, admission à débit fixe                         | Basma      | Q2, Q4, Q12, Q13                      |
| [0011](../adr/0011-cache-catalogue.md)             | Catalogue : modèle de lecture séparé (CQRS) et cache Redis                                                  | Basma      | Q4, Q14                               |
| [0012](../adr/0012-frontend-meme-origine.md)       | Application web : l'API appelée par la même origine, jetons en mémoire                                      | Basma      | Q4, Q5, Q11                           |
| [0013](../adr/0013-coherence-stock.md)             | Stock des places dans PostgreSQL, bloqué par une mise à jour conditionnelle                                 | Siham      | Q1, Q2, Q7                            |
| [0014](../adr/0014-saga-paiement.md)               | Saga de paiement orchestrée par la réservation, prestataire appelé hors transaction                         | Siham      | Q1, Q3, Q6, Q7                        |
| [0015](../adr/0015-communication.md)               | Communication synchrone pour l'acheteur, asynchrone entre les services                                      | Siham      | Q1, Q2, Q3, Q7, Q9, Q10               |

## Sujets imposés par le projet

Le sujet exige au moins 12 ADR, dont ces cinq sujets.

| Sujet imposé        | ADR                                                | État                                       |
|---------------------|----------------------------------------------------|--------------------------------------------|
| Style architectural | [0005](../adr/0005-style-architectural.md)         | Écrit                                      |
| Découpage           | [0004](../adr/0004-decoupage-services.md)          | Écrit                                      |
| Communication       | [0015](../adr/0015-communication.md)               | Écrit                                      |
| Cohérence du stock  | [0013](../adr/0013-coherence-stock.md)             | Écrit (action V5 de la revue ATAM, PR #54) |
| Sécurité            | [0006](../adr/0006-securite-oidc-jetons-signes.md) | Écrit                                      |
