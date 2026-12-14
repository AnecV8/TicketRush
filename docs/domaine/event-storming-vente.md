# Event Storming — Vente : de la réservation au billet émis

Partie Vente, rédigée par Siham. Suite de la [partie accès](event-storming-acces.md) de Basma, même notation ; le parcours complet est assemblé dans [event-storming.md](event-storming.md).

## Le flux

```mermaid
flowchart LR
  classDef evt fill:#ffb74d,stroke:#e65100,color:#000
  classDef cmd fill:#64b5f6,stroke:#0d47a1,color:#000
  classDef act fill:#fff9c4,stroke:#f9a825,color:#000
  classDef agg fill:#ffee58,stroke:#f57f17,color:#000
  classDef pol fill:#ce93d8,stroke:#4a148c,color:#000
  classDef ext fill:#f48fb1,stroke:#880e4f,color:#000
  classDef vue fill:#a5d6a7,stroke:#1b5e20,color:#000
  classDef hot fill:#ef5350,stroke:#b71c1c,color:#fff

  E0[VenteProgrammee · catalogue]:::evt --> P0[Dès qu'une vente est programmée : créer son stock]:::pol --> E1[StockOuvert]:::evt

  subgraph RES[Réservation et paiement]
    ACH([Acheteur admis]):::act --> V1[/Plan de salle : places libres/]:::vue
    V1 --> C1[Réserver des places avec le jeton d'admission]:::cmd --> A1[Stock de la vente]:::agg
    A1 --> E2[PlacesBloquees]:::evt
    A1 --> E3[ReservationRefusee : place déjà prise]:::evt
    E2 --> C2[Payer la réservation]:::cmd --> A2[Réservation]:::agg --> PSP[Prestataire de paiement]:::ext
    PSP --> E4[PaiementAccepte]:::evt
    PSP --> E5[PaiementRefuse]:::evt
    PSP --> E6[PaiementSansReponse]:::evt
    E4 --> P1[Dès qu'un paiement est accepté : vendre les places et émettre les billets]:::pol --> E7[VenteConfirmee]:::evt
    E7 --> E8[BilletsEmis]:::evt
    E5 --> P2[Dès qu'un paiement est refusé : libérer les places, compensation]:::pol --> E9[PlacesLiberees]:::evt
    E6 --> P3[Prestataire muet : garder les places, l'acheteur peut réessayer]:::pol --> E2
    T([Horloge]):::act --> P4[Toutes les 5 s : expirer les réservations de plus de 5 min]:::pol --> E10[ReservationExpiree]:::evt --> E9
    E7 --> P5[Si c'était la dernière place]:::pol --> E11[StockEpuise]:::evt
    H1{{"Paiement accepté après l'expiration : rembourser ? Dette D18"}}:::hot
  end

  E11 --> FILE[File d'attente : fermer la file]:::ext
  E7 --> ANA[Analytique : compter la vente]:::ext
```

## Les événements de la vente, dans l'ordre du temps

| #  | Événement            | Déclenché par                                   | Agrégat     | Ce qu'il change                                         | Publié sur `reservation.evenements` ? |
|----|----------------------|-------------------------------------------------|-------------|---------------------------------------------------------|---------------------------------------|
| 1  | `StockOuvert`        | `VenteProgrammee` reçu du catalogue             | Stock       | Les places existent pour la réservation, toutes libres  | Non : état interne                    |
| 2  | `PlacesBloquees`     | Réserver (acheteur admis)                       | Stock       | 1 à 4 places à cet acheteur pour 5 min                  | Non                                   |
| 3  | `ReservationRefusee` | Réserver une place déjà prise                   | Stock       | Rien : l'acheteur choisit d'autres places (409)         | Non : métrique `ticketrush.reservations` |
| 4  | `PaiementAccepte`    | Prestataire de paiement                         | Réservation | Déclenche la confirmation                               | Non                                   |
| 5  | `VenteConfirmee`     | Politique « paiement accepté »                  | Réservation | Places vendues                                          | Oui ([contrat](../../contrats/reservation/VenteConfirmee.v1.schema.json)) |
| 6  | `BilletsEmis`        | Même transaction que la vente                   | Stock       | Un billet par place, clé = la place                     | Non                                   |
| 7  | `PaiementRefuse`     | Prestataire de paiement                         | Réservation | Compensation : places libérées                          | Non                                   |
| 8  | `PaiementSansReponse`| Délai de 2 s dépassé, erreur ou disjoncteur     | Réservation | Places gardées, nouvel essai possible                   | Non                                   |
| 9  | `ReservationExpiree` | Horloge, 5 min sans paiement                    | Réservation | Places libérées                                         | Non                                   |
| 10 | `StockEpuise`        | Dernière place vendue                           | Stock       | La file d'attente ferme la file                         | Oui ([contrat](../../contrats/reservation/StockEpuise.v1.schema.json)) |

## Règles protégées par les agrégats

- **Stock** : une place n'appartient qu'à une réservation à la fois ; une place vendue ne redevient jamais libre ([ADR 0013](../adr/0013-coherence-stock.md)).
- **Réservation** : 1 à 4 places ; on ne paie qu'une réservation bloquée et non expirée ; une réservation confirmée n'expire jamais ([ADR 0014](../adr/0014-saga-paiement.md)).

## Points chauds tranchés

| #  | Question                                                        | Décision                                                                      |
|----|-----------------------------------------------------------------|-------------------------------------------------------------------------------|
| H3 | Nom et contenu de l'événement « stock épuisé » (partie accès)   | `StockEpuise` : spectacle et nombre de places vendues, publié une seule fois   |
| H4 | Jeton d'admission vérifié par la passerelle, la réservation, ou les deux ? | Les deux (ADR 0006) ; seule la réservation vérifie la vente du jeton |
