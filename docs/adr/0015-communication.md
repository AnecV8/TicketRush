# ADR 0015 — Communication : synchrone pour l'acheteur, asynchrone entre les services

Statut : Accepté

Date : 2026-12-14

Scénario(s) de qualité concerné(s) : Q1, Q2, Q3, Q7, Q9, Q10

## Contexte
Le sujet impose une décision sur la communication. Les ADR déjà écrits l'ont tranchée morceau par morceau : le bus d'événements ([ADR 0001](0001-broker-evenements.md)), le découpage où un service ne touche pas les données d'un autre ([ADR 0004](0004-decoupage-services.md)), les services événementiels ([ADR 0005](0005-style-architectural.md)), la boîte d'envoi ([ADR 0009](0009-boite-envoi-catalogue.md)) et la saga de paiement ([ADR 0014](0014-saga-paiement.md)). Cet ADR rassemble la règle en un seul endroit.

Deux besoins s'opposent. L'acheteur attend une réponse immédiate : il veut savoir tout de suite si ses places sont bloquées et si son paiement est passé (Q2). Entre les services, un appel direct lie leurs pannes : si la réservation appelait le catalogue à chaque demande, l'arrêt du catalogue arrêterait la vente (Q7), et chaque nouveau consommateur obligerait à modifier le producteur (Q10).

## Décision
- **Synchrone entre l'utilisateur et un service** : HTTP et JSON, toujours par la passerelle ([ADR 0008](0008-technologie-passerelle.md)). Chaque requête reçoit une réponse définitive (201, 409, 402, 503…) et peut être rejouée sans effet en double grâce à la clé d'idempotence.
- **Asynchrone entre les services** : aucun appel HTTP d'un service à un autre. Un service publie des faits passés (`VenteProgrammee`, `VenteConfirmee`, `StockEpuise`…) sur son topic Redpanda, par sa boîte d'envoi, avec un contrat versionné dans `contrats/`. Les consommateurs les traitent sans effet en double et gardent leur propre copie des données dont ils ont besoin (la réservation a son stock, construit à partir de `VenteProgrammee`).
- **Un seul appel synchrone sortant** : vers le prestataire de paiement, système externe qui n'a pas de bus d'événements. Il se fait hors transaction, avec des délais, un disjoncteur et une clé d'idempotence ([ADR 0014](0014-saga-paiement.md)).

## Alternatives écartées
- Tout en HTTP entre les services : simple à suivre, mais une panne se propage d'un service à l'autre (Q7), et la latence s'additionne sur le chemin de la réservation (Q2).
- Tout en asynchrone, y compris pour l'acheteur (commande déposée sur le bus, résultat lu plus tard) : l'acheteur ne saurait pas tout de suite si ses places sont bloquées. Cela ajoute une attente et un mécanisme de consultation sans gain pour Q1, déjà garanti par PostgreSQL ([ADR 0013](0013-coherence-stock.md)).
- Base de données partagée comme moyen d'échange : couplage fort, contraire à l'[ADR 0004](0004-decoupage-services.md).

## Conséquences
- **+** Un service arrêté n'arrête pas les autres : la vente continue sans l'analytique, qui rattrape son retard au redémarrage (Q9).
- **+** Ajouter un consommateur ne modifie pas le producteur : l'analytique lit les topics existants (Q10).
- **+** Aucun fait n'est perdu entre la base et le bus, grâce à la boîte d'envoi (Q1, Q3).
- **−** Cohérence à terme entre les services : le tableau de bord de l'organisateur a quelques secondes de retard (Q6), et la réservation ne connaît une vente qu'une fois `VenteProgrammee` reçue.
- **−** Un parcours traverse plusieurs services et le bus : pour le suivre, il faut la trace distribuée d'OpenTelemetry ([ADR 0002](0002-stack-observabilite.md)).
