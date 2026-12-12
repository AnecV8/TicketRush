# 2. Contraintes

Les contraintes ne se discutent pas : elles sont imposées par le sujet, l'équipe ou la réglementation. Chaque choix d'architecture doit les respecter.

## Contraintes techniques

| #   | Contrainte                                                                                                         | Origine            | Conséquence                                                                                                            |
|-----|--------------------------------------------------------------------------------------------------------------------|--------------------|------------------------------------------------------------------------------------------------------------------------|
| T1  | Tout le système se lance en une commande, en conteneurs                                                            | Sujet              | Docker Compose ([section 7](07-vue-deploiement.md)), Q11                                                               |
| T2  | Le test de charge (50 000 acheteurs virtuels, 5 000 places) tourne sur un seul poste, en même temps que le système | Sujet, matériel    | Composants légers, mémoire limitée par conteneur, échantillonnage des traces ([section 8](08-concepts-transverses.md)) |
| T3  | Traces, métriques et journaux en OpenTelemetry                                                                     | Sujet              | [ADR 0002](../adr/0002-stack-observabilite.md)                                                                         |
| T4  | Diagrammes C4 écrits sous forme de code et versionnés                                                              | Sujet              | Structurizr DSL dans [`docs/c4/workspace.dsl`](../c4/workspace.dsl), validé en CI                                      |
| T5  | Le prestataire de paiement est simulé, et volontairement instable                                                  | Sujet              | Délais, nouvelles tentatives et compensations obligatoires côté réservation                                            |
| T6  | Un seul langage backend, que les trois membres maîtrisent                                                          | Équipe             | Java 21 et Spring Boot ([ADR 0003](../adr/0003-stack-technique.md))                                                    |
| T7  | Outils libres ou gratuits, exécutables hors ligne pendant la soutenance                                            | Budget, soutenance | Pas de service SaaS sur le chemin critique ; Keycloak, Redpanda, PostgreSQL, Redis en conteneurs                       |

## Contraintes organisationnelles

| #   | Contrainte                                                                                           | Conséquence                                                                           |
|-----|------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| G1  | Trinôme : partie commune et 4 modules, dont au moins un de niveau 3                                  | Catalogue, File d'attente, Réservation et paiement, Analytique temps réel             |
| G2  | Trois personnes en alternance, disponibles à temps partiel, sur un semestre en quatre jalons         | Un responsable par contexte délimité, travail en parallèle, peu de réunions           |
| G3  | Un seul dépôt Git ; pas de push direct sur `main`, chaque pull request est relue par un autre membre | Monorepo, CI commune, fonctions de fitness appliquées à tous les services             |
| G4  | Chaque membre doit pouvoir défendre toutes les décisions et expliquer tout le code                   | ADR courts et justifiés, relecture croisée, conventions communes (gabarit de service) |
| G5  | En soutenance : panne injectée pendant la vente sous charge, puis un ADR à rédiger en 20 minutes     | Pannes rendues visibles (Q8), modèle d'ADR prêt à l'emploi                            |

## Contraintes réglementaires

| #   | Contrainte                                          | Conséquence                                                                                                                 |
|-----|-----------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------|
| R1  | RGPD : les acheteurs sont des personnes identifiées | Données personnelles limitées au nécessaire ; aucun identifiant d'acheteur dans les métriques ni en clair dans les journaux |
| R2  | PCI DSS : données de carte bancaire                 | Aucune donnée de carte ne transite ni n'est stockée chez TicketRush : le prestataire de paiement les gère seul              |
