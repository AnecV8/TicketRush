# 1. Introduction et objectifs

TicketRush est une plateforme de billetterie pour concerts et événements sportifs. Lors des mises en vente les plus attendues, plusieurs centaines de milliers de personnes se connectent au même instant pour quelques milliers de places.

## Objectifs métier

| #   | Objectif                                                                                                      | Pourquoi c'est important                                                         |
|-----|---------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| O1  | Ne jamais vendre deux fois la même place                                                                      | Une survente coûte un remboursement, un litige et la confiance de l'organisateur |
| O2  | Absorber le pic d'ouverture d'une vente sans tomber                                                           | Une panne au moment de l'ouverture fait perdre toute la vente                    |
| O3  | Rester équitable : les acheteurs accèdent à la vente dans l'ordre d'arrivée, les robots ne passent pas devant | Sans équité, le public se détourne de la plateforme au profit du marché noir     |
| O4  | Continuer à vendre quand un composant ou le prestataire de paiement tombe                                     | Les pannes partielles sont certaines à cette échelle                             |
| O5  | Donner à l'organisateur une vue de ses ventes en temps réel                                                   | Il pilote la vente (ouverture de places, communication) pendant qu'elle a lieu   |

## Qualités prioritaires

Les cinq qualités qui guident l'architecture, dans l'ordre. Le détail et la mesure de chaque scénario sont dans la [section 10](10-qualite.md).

| Priorité | Qualité                        | Scénarios    | Objectif servi |
|----------|--------------------------------|--------------|----------------|
| 1        | Intégrité (cohérence du stock) | Q1           | O1             |
| 2        | Performance et charge au pic   | Q2, Q4, Q14  | O2             |
| 3        | Disponibilité et résilience    | Q3, Q7, Q9   | O4             |
| 4        | Équité et sécurité             | Q5, Q12, Q13 | O3             |
| 5        | Observabilité                  | Q6, Q8       | O4, O5         |

## Parties prenantes

| Partie prenante                                | Rôle                                                                        | Attentes                                                                                                         | Scénarios       |
|------------------------------------------------|-----------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------|-----------------|
| Acheteur                                       | Rejoint la file d'attente, réserve et paie sa place                         | Une position et un temps d'attente clairs, une chance égale face aux autres, un billet valide une fois payé      | Q1, Q2, Q4, Q12 |
| Organisateur                                   | Met en vente ses événements et suit ses ventes                              | Aucune survente, des ventes visibles en temps réel, un catalogue à jour                                          | Q1, Q6, Q14     |
| Prestataire de paiement (externe)              | Débite les acheteurs ; simulé et instable dans le projet                    | Des demandes idempotentes : un même paiement n'est jamais débité deux fois                                       | Q3              |
| Exploitation (astreinte)                       | Surveille la vente et intervient en cas d'incident                          | Voir en moins d'une minute quel service est en cause ; des SLO et des alertes fiables                            | Q7, Q8, Q9      |
| Responsable sécurité et protection des données | Veille aux risques de fraude et au respect du RGPD                          | Aucune requête non authentifiée sur les services, aucune donnée de carte stockée, aucun secret dans les journaux | Q5, Q13         |
| Équipe de développement (Basma, Mariam, Sihem) | Construit et fait évoluer les services                                      | Des frontières claires entre services, un lancement en une commande, des règles vérifiées en CI                  | Q10, Q11        |
| Comité d'architecture (enseignant)             | Évalue le dossier, injecte une panne et une exigence nouvelle en soutenance | Des décisions justifiées par des scénarios mesurés, une démonstration sous charge                                | Tous            |
