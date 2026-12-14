# Contextes délimités et carte de contexte

Rédigé par Basma. Chaque relation est marquée « à confirmer » tant que la personne responsable de l'autre contexte (Siham ou Mariam) ne l'a pas relue. On les valide ensemble en séance de mise en commun.

## Sous-domaines et contextes délimités

Un contexte délimité est la frontière dans laquelle un mot a un sens précis (voir le [glossaire](../arc42/12-glossaire.md)). Ici, un contexte correspond à un service (ADR 0004). Le classement des sous-domaines est assemblé par Siham : chaque responsable a classé ou confirmé ses contextes.

| Contexte délimité       | Sous-domaine | Pourquoi                                                                                                                                             | Service            | Responsable | Statut                         |
|-------------------------|--------------|------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------|-------------|--------------------------------|
| File d'attente          | Cœur         | Absorber le pic et garantir l'équité, c'est ce qui distingue TicketRush d'une boutique en ligne ordinaire                                            | `file-attente`     | Basma       | Classé par Basma               |
| Réservation et paiement | Cœur         | Zéro survente : la promesse principale faite à l'organisateur                                                                                        | `reservation`      | Sihem       | Confirmé par Sihem             |
| Catalogue               | Support      | Nécessaire et propre au métier (spectacles, salles, plans de salle), mais pas différenciant : conçu simplement, en CQRS pour tenir la lecture au pic | `catalogue`        | Basma       | Classé par Basma               |
| Analytique temps réel   | Support      | Utile à l'organisateur, mais la vente fonctionne sans elle                                                                                           | `analytique`       | Mariam      | Confirmé par Mariam            |
| Identité                | Générique    | Problème résolu partout : on utilise Keycloak au lieu de le développer                                                                               | Keycloak           | Basma       | Classé par Basma               |
| Paiement                | Générique    | Assuré par un prestataire externe, simulé dans le projet                                                                                             | Prestataire simulé | Siham       | Confirmé par Siham             |

La passerelle d'API n'est pas un contexte délimité : elle ne porte aucune logique métier (authentification, routage, limitation de débit seulement).

Conséquence de ce classement : l'effort de conception va d'abord aux deux contextes cœur (domaine hexagonal soigné, tests des règles), le catalogue reste simple, et rien n'est développé pour l'identité ni le paiement.

## Carte de contexte

`A` = amont : il impose ou fournit le modèle. `V` = aval : il dépend de l'amont.

```mermaid
flowchart LR
  classDef coeur fill:#ffcdd2,stroke:#b71c1c,color:#000
  classDef support fill:#fff9c4,stroke:#f9a825,color:#000
  classDef generique fill:#e0e0e0,stroke:#616161,color:#000

  CAT[Catalogue<br/>support]:::support
  FILE[File d'attente<br/>cœur]:::coeur
  RES[Réservation et paiement<br/>cœur]:::coeur
  ANA[Analytique temps réel<br/>support]:::support
  IDN[Identité · Keycloak<br/>générique]:::generique
  PAY[Prestataire de paiement<br/>générique, externe]:::generique

  CAT -- "R1 · A → V · Client / Fournisseur<br/>événements publiés" --> RES
  CAT -- "R2 · A → V · Conformiste<br/>VenteProgrammee" --> FILE
  FILE -- "R3 · A → V · Langage publié<br/>jeton d'admission signé" --> RES
  RES -- "R4 · A → V · Conformiste<br/>StockEpuise" --> FILE
  RES -- "R5 · A → V · Conformiste<br/>événements publiés" --> ANA
  FILE -- "R6 · A → V · Conformiste<br/>événements publiés" --> ANA
  IDN -- "R7 · A → V · Conformiste<br/>OIDC, jetons d'accès" --> FILE
  IDN -- "R7" --> RES
  PAY -- "R8 · A → V · Couche anticorruption" --> RES
  CAT -- "R9 · A → V · Conformiste<br/>VenteProgrammee" --> ANA
```

## Les relations

| #   | Amont → aval                          | Relation                                 | Ce qui passe                                                                          | Pourquoi ce type de relation                                                                                                                                                                                                              | Statut                                   |
|-----|---------------------------------------|------------------------------------------|---------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------|
| R1  | Catalogue → Réservation               | Client / Fournisseur, événements publiés | `catalogue.evenements` : spectacles, places, catégories et prix                       | La réservation garde sa propre copie des places (ADR 0004). Elle exprime ses besoins, le catalogue s'engage sur un contrat versionné dans `contrats/`                                                                                     | Proposé par Basma, confirmé par Sihem |
| R2  | Catalogue → File d'attente            | Conformiste                              | `VenteProgrammee` : spectacle et heure d'ouverture                                    | La file n'a besoin que de l'heure d'ouverture : elle reprend le modèle du catalogue tel quel, sans traduction                                                                                                                             | Proposé par Basma                        |
| R3  | File d'attente → Réservation          | Langage publié                           | Le jeton d'admission signé, présenté par l'acheteur à chaque réservation              | Le format du jeton (champs, durée, signature) est documenté et stable : il est vérifié sans appeler la file, donc sans couplage temporel. Vérifié par la passerelle puis par la réservation, qui contrôle en plus la vente (H4 tranché, ADR 0006) | Proposé par Basma, confirmé par Sihem |
| R4  | Réservation → File d'attente          | Conformiste                              | `StockEpuise` ([contrat](../../contrats/reservation/StockEpuise.v1.schema.json)), publié une fois par vente                                   | La file ferme dès qu'il n'y a plus rien à vendre ; elle reprend l'événement de Sihem tel quel                                                                                                                                             | Confirmé par Sihem                    |
| R5  | Réservation → Analytique              | Conformiste, événements publiés          | `reservation.evenements`, dont `VenteConfirmee`                                       | L'analytique consomme sans rien demander au producteur, et peut rejouer le flux (ADR 0001)                                                                                                                                                | Confirmé par Mariam                      |
| R6  | File d'attente → Analytique           | Conformiste, événements publiés          | `file-attente.evenements` : entrées, doublons, admissions (pas d'abandons, ADR 0010)  | Longueur de la file et admissions par seconde sur le tableau de bord de l'organisateur                                                                                                                                                    | Proposé par Basma, confirmé par Mariam   |
| R7  | Identité → tous les contextes         | Conformiste                              | Jetons d'accès OIDC : identifiant du compte (`sub`) et rôles (acheteur, organisateur) | Sous-domaine générique : on adopte le modèle standard d'OIDC au lieu d'en inventer un                                                                                                                                                     | Proposé par Basma                        |
| R8  | Prestataire de paiement → Réservation | Couche anticorruption                    | Demandes de débit et résultats                                                        | Le modèle du prestataire ne doit pas entrer dans le domaine : un adaptateur traduit vers un port du domaine (architecture hexagonale, ADR 0005)                                                                                           | Confirmé par Sihem : adaptateur PrestatairePaiementHttp                    |
| R9  | Catalogue → Analytique                | Conformiste, événements publiés          | `VenteProgrammee` : spectacle et organisateur                                         | L'analytique ne montre à un organisateur que ses propres spectacles ([ADR 0007](../adr/0007-traitement-flux-analytique.md))                                                                                                               | Proposé par Mariam                       |

## Ce que la carte montre

- **Pas de cycle synchrone.** R3 et R4 vont dans les deux sens entre la file et la réservation, mais aucun n'est un appel : le jeton est porté par l'acheteur, et le stock épuisé passe par Redpanda. Aucun des deux services n'attend l'autre pour répondre.
- **Loi de Conway.** Les frontières suivent l'équipe : Basma porte la file, le catalogue et l'identité, Sihem la réservation et le paiement, Mariam l'analytique. Chaque relation entre deux responsables est un contrat écrit (schéma d'événement ou format de jeton), pas un accord oral.