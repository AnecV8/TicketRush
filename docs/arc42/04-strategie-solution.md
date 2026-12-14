# 4. Stratégie de solution

Les choix structurants et le scénario de qualité que chacun sert. TicketRush tient ses deux promesses principales, absorber le pic (Q4) et ne jamais vendre deux fois une place (Q1), en séparant les deux problèmes : la file d'attente limite le débit, et la réservation garantit la cohérence du stock à ce débit.

| Problème | Choix | Scénarios servis | Décision |
|---|---|---|---|
| Découper le système | Un service par contexte délimité, en petit nombre, hexagonal à l'intérieur ; les services échangent des événements, pas d'appel HTTP entre eux | Q7, Q10 | [ADR 0004](../adr/0004-decoupage-services.md), [ADR 0005](../adr/0005-style-architectural.md) |
| Faire circuler les faits | Bus d'événements Redpanda, un topic par contexte ; boîte d'envoi (outbox) dans chaque producteur, pour qu'aucun fait ne se perde | Q3, Q6, Q9 | [ADR 0001](../adr/0001-broker-evenements.md), [ADR 0009](../adr/0009-boite-envoi-catalogue.md), [ADR 0015](../adr/0015-communication.md) |
| Absorber le pic d'arrivées | File d'attente virtuelle dans Redis, tirage au sort avant l'ouverture, admission à débit fixe | Q4, Q12, Q13 | [ADR 0010](../adr/0010-file-attente.md) |
| Tenir les lectures au pic | Catalogue en CQRS, lectures mises en cache dans Redis | Q14 | [ADR 0011](../adr/0011-cache-catalogue.md) |
| Ne jamais vendre deux fois une place | Stock dans PostgreSQL seul, bloqué par une mise à jour conditionnelle ; billet dont la clé est la place | Q1, Q2 | [ADR 0013](../adr/0013-coherence-stock.md) |
| Payer malgré un prestataire instable | Saga orchestrée, appel hors transaction, blocage de 5 min, idempotence, disjoncteur | Q3, Q7 | [ADR 0014](../adr/0014-saga-paiement.md) |
| Protéger l'accès et l'équité | OpenID Connect avec Keycloak, jetons signés vérifiés à la passerelle et dans chaque service ; un seul point d'entrée | Q5, Q13 | [ADR 0006](../adr/0006-securite-oidc-jetons-signes.md), [ADR 0008](../adr/0008-technologie-passerelle.md) |
| Informer l'organisateur en direct | Consommateur idempotent, agrégats dans PostgreSQL, tableau de bord en SSE | Q6, Q9 | [ADR 0007](../adr/0007-traitement-flux-analytique.md) |
| Diagnostiquer une panne | OpenTelemetry partout, Grafana tout-en-un, alertes versionnées | Q8 | [ADR 0002](../adr/0002-stack-observabilite.md) |
| Livrer à trois, à temps partiel | Une seule stack (Java Spring Boot, React), un gabarit de service commun, lancement en une commande | Q11 | [ADR 0003](../adr/0003-stack-technique.md), [ADR 0012](../adr/0012-frontend-meme-origine.md) |

Le point de sensibilité commun à ces choix est le **débit d'admission** de la file : trop haut, la réservation et sa base saturent, et Q2 se dégrade (Q1 reste garanti) ; trop bas, l'attente s'allonge et des places restent invendues (risque R3).
