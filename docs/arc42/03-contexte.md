# 3. Contexte et périmètre

Diagramme de contexte : [`docs/c4/workspace.dsl`](../c4/workspace.dsl) (vue `systemContext`).

## Contexte métier

| Partenaire                        | Ce qu'il envoie à TicketRush                                       | Ce qu'il reçoit                                                     |
|-----------------------------------|--------------------------------------------------------------------|---------------------------------------------------------------------|
| Acheteur                          | Recherche d'événements, entrée dans la file, réservation, paiement | Catalogue, position et temps d'attente, place réservée, billet émis |
| Organisateur                      | Événements, salles, plans de salle et tarifs                       | Ventes en temps réel sur son tableau de bord                        |
| Prestataire de paiement (externe) | Résultat du paiement : accepté, refusé, ou pas de réponse          | Demande de débit, avec une clé d'idempotence                        |

Un acteur malveillant est pris en compte sans être un partenaire : robots qui ouvrent des milliers de sessions, revendeurs qui cherchent à passer devant la file, rejeu ou falsification de jetons. Les parades sont décrites par le scénario Q13 et les modèles de menaces STRIDE de l'[accès à la vente](../securite/stride-acces.md) et de la [réservation](../securite/stride-reservation.md).

### Périmètre

| Dans le périmètre                                             | Hors périmètre                                                            |
|---------------------------------------------------------------|---------------------------------------------------------------------------|
| Catalogue et recherche (événements, salles, plans de salle)   | Gestion multi-organisateurs (isolation, rôles, audit) : module non retenu |
| File d'attente virtuelle et admission dans la vente           | Revente entre particuliers et billets infalsifiables : module non retenu  |
| Réservation temporaire, paiement simulé et émission du billet | Contrôle d'accès à l'entrée de la salle                                   |
| Analytique temps réel des ventes pour l'organisateur          | Paiement réel, facturation, remboursements hors compensation de la saga   |
| Authentification des acheteurs et des organisateurs (OIDC)    | Notifications par e-mail ou SMS                                           |

## Contexte technique

| Interface                         | Partenaire              | Protocole et format                                    | Entrée dans le système                                                                |
|-----------------------------------|-------------------------|--------------------------------------------------------|---------------------------------------------------------------------------------------|
| Parcours acheteur et organisateur | Navigateur              | HTTPS, JSON                                            | Passerelle d'API, seul point d'entrée ([ADR 0004](../adr/0004-decoupage-services.md)) |
| Connexion des utilisateurs        | Navigateur              | OpenID Connect, code d'autorisation + PKCE             | Keycloak, puis jeton d'accès vérifié par la passerelle                                |
| Paiement                          | Prestataire de paiement | HTTPS, JSON : `POST /paiements`, clé d'idempotence = identifiant de la réservation, réponse en 2 s au plus ([ADR 0014](../adr/0014-saga-paiement.md)) | Appel sortant du service Réservation                                                  |

Les échanges entre services (événements Redpanda, télémétrie OTLP) sont internes : ils sont décrits dans la [vue des blocs](05-vue-blocs.md) et les [concepts transverses](08-concepts-transverses.md).
