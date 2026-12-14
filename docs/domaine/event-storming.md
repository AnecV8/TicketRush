# Event Storming — le parcours d'achat complet

Assemblage des trois parties de l'Event Storming, fait par Siham : la [partie accès](event-storming-acces.md) de Basma (de l'arrivée à l'admission), la [partie vente](event-storming-vente.md) de Siham (de la réservation au billet émis) et la [partie plateforme](event-storming-plateforme.md) de Mariam (événements consommés par l'analytique, incidents), résumée ici en fin de parcours. Chaque partie garde le détail de ses événements, de ses règles et de ses points chauds ; ce document montre comment elles s'emboîtent.

## Le parcours en un coup d'œil

Les événements clés seulement, de la programmation de la vente au billet. Même notation que les deux parties.

```mermaid
flowchart LR
  classDef evt fill:#ffb74d,stroke:#e65100,color:#000
  classDef cmd fill:#64b5f6,stroke:#0d47a1,color:#000
  classDef act fill:#fff9c4,stroke:#f9a825,color:#000
  classDef pol fill:#ce93d8,stroke:#4a148c,color:#000
  classDef ext fill:#f48fb1,stroke:#880e4f,color:#000

  subgraph CAT[Catalogue · Basma]
    ORG([Organisateur]):::act --> C1[Programmer la vente]:::cmd --> E1[VenteProgrammee]:::evt
  end

  subgraph IDN[Identité · Keycloak]
    ACH([Acheteur]):::act --> C2[Se connecter]:::cmd --> E2[AcheteurAuthentifie]:::evt
  end

  subgraph FILE[File d'attente · Basma]
    C3[Rejoindre la file]:::cmd --> E4[AcheteurEntreDansLaFile]:::evt
    E6[VenteOuverte]:::evt --> E4
    E4 --> E7[AcheteurAdmis]:::evt --> E8[JetonAdmissionEmis]:::evt
    E12[FileFermee]:::evt
  end

  subgraph RES[Réservation et paiement · Siham]
    C5[Réserver avec le jeton]:::cmd --> R2[PlacesBloquees]:::evt
    R2 --> C6[Payer]:::cmd --> PSP[Prestataire de paiement]:::ext
    PSP --> R5[VenteConfirmee]:::evt --> R6[BilletsEmis]:::evt
    R5 --> R10[StockEpuise]:::evt
    R1[StockOuvert]:::evt
  end

  subgraph ANA[Analytique · Mariam]
    T1[Tableau de bord de la vente en direct]:::pol
  end

  E1 --> E6
  E1 --> R1
  E2 --> C3
  E8 --> C5
  R10 --> E12
  R5 --> T1
  E4 --> T1
```

## Les jonctions entre les parties

C'est là que les parties se parlent : chaque jonction est un contrat, et un changement d'un côté doit être vérifié de l'autre.

| # | De → vers | Ce qui passe | Comment | Référence |
|---|---|---|---|---|
| J1 | Catalogue → File d'attente | `VenteProgrammee` : l'heure d'ouverture | `catalogue.evenements` | Carte de contexte R2 |
| J2 | Catalogue → Réservation | `VenteProgrammee` : les places, leur catégorie et leur prix ; la réservation crée son propre stock (`StockOuvert`) | `catalogue.evenements` | Carte de contexte R1, [ADR 0013](../adr/0013-coherence-stock.md) |
| J3 | File d'attente → Réservation | Le jeton d'admission signé, présenté par l'acheteur ; vérifié par la passerelle puis par la réservation, qui contrôle en plus la vente | En-tête `Jeton-Admission` | Carte de contexte R3, ADR 0006 |
| J4 | Réservation → File d'attente | `StockEpuise` : plus rien à vendre, la file se ferme (`FileFermee`) | `reservation.evenements`, [contrat](../../contrats/reservation/StockEpuise.v1.schema.json) | Carte de contexte R4 |
| J5 | Réservation → Analytique | `VenteConfirmee` : les places vendues et le montant | `reservation.evenements`, [contrat](../../contrats/reservation/VenteConfirmee.v1.schema.json) | Carte de contexte R5, ADR 0007 |
| J6 | File d'attente → Analytique | Entrées, doublons et admissions | `file-attente.evenements` | Carte de contexte R6 |

## Points chauds de la mise en commun

| # | Question | Décision |
|---|---|---|
| H2 | Débit d'admission N de la file : combien d'acheteurs la réservation absorbe-t-elle par seconde ? | Fixé par Basma dans l'ADR 0010 ; la requête de blocage tient 50 000 acheteurs concurrents sur 5 000 places sans survente ([preuve SQL](../../load-tests/README.md)) |
| H3 | Nom et contenu de l'événement « stock épuisé » | `StockEpuise` : spectacle et nombre de places vendues, publié une seule fois par vente |
| H4 | Qui vérifie le jeton d'admission ? | La passerelle et la réservation (défense en profondeur, ADR 0006) ; seule la réservation vérifie que la vente du jeton est celle demandée |

## Où trouver le détail

- [Partie accès](event-storming-acces.md) : les 12 événements de l'arrivée à l'admission, les règles de l'agrégat FileAttente.
- [Partie vente](event-storming-vente.md) : les 10 événements de la réservation au billet, les règles des agrégats Stock et Réservation.
- [Carte de contexte](carte-de-contexte.md) : les relations R1 à R8 entre les contextes.
