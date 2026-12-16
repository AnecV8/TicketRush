# Event Storming — Accès : de l'arrivée à l'admission

Partie rédigée par Basma, à assembler en séance de mise en commun avec celles de Siham (de la réservation au billet émis) et de Mariam (événements consommés par l'analytique, incidents). L'assemblage final est fait par Siham.

Notation d'Event Storming (Brandolini), avec les couleurs habituelles des post-it :

| Post-it | Couleur | Sens |
|---|---|---|
| Événement | orange | Un fait du domaine, au passé |
| Commande | bleu | Une intention, qui déclenche un événement |
| Acteur | jaune pâle | Qui émet la commande |
| Agrégat | jaune | Ce qui reçoit la commande et protège ses règles |
| Politique | lilas | « Dès que… alors… » : réaction automatique à un événement |
| Système externe | rose | Hors de notre contrôle |
| Vue | vert | Ce que l'acteur lit pour décider |
| Point chaud | rouge | Question ouverte ou désaccord, à trancher |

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

  subgraph CAT[Catalogue]
    ORG([Organisateur]):::act --> C1[Programmer la vente]:::cmd --> A1[Spectacle]:::agg --> E1[VenteProgrammee]:::evt
    V1[/Fiche du spectacle et plan de salle/]:::vue
  end

  subgraph IDN[Identité]
    ACH([Acheteur]):::act --> C2[Se connecter]:::cmd --> K[Keycloak]:::ext --> E2[AcheteurAuthentifie]:::evt
  end

  subgraph FILE[File d'attente]
    C3[Rejoindre la file]:::cmd --> A2[FileAttente de la vente]:::agg
    A2 --> E3[AcheteurEntreEnSalleAttente]:::evt
    A2 --> E4[AcheteurEntreDansLaFile]:::evt
    A2 --> E5[EntreeEnDoubleRamenee]:::evt
    H1{{Ordre de la salle d'attente : arrivée ou tirage ?}}:::hot
    E6[VenteOuverte]:::evt --> P1[Dès l'ouverture : ranger la salle d'attente en tête de file]:::pol --> E4
    V2[/Position et temps d'attente/]:::vue
    P2[Tant que la vente est ouverte : admettre N acheteurs par seconde]:::pol --> C4[Admettre le lot suivant]:::cmd --> A2
    A2 --> E7[AcheteurAdmis]:::evt --> E8[JetonAdmissionEmis]:::evt
    H2{{Valeur de N : capacité mesurée de la réservation}}:::hot
    E9[JetonAdmissionExpire]:::evt
    E10[AcheteurAAbandonne]:::evt
    E11[JetonAdmissionRefuse]:::evt
    P3[Dès que le stock est épuisé : fermer la file]:::pol --> E12[FileFermee]:::evt
  end

  subgraph RES[Réservation et paiement · Siham]
    C5[Réserver une place avec le jeton]:::cmd
    E13[StockEpuise]:::evt
  end

  E1 --> V1
  V1 --> ACH
  E2 --> C3
  E4 --> V2
  E3 --> V2
  V2 --> ACH
  E8 --> C5
  E13 --> P3
```

## Les événements de l'accès, dans l'ordre du temps

| # | Événement | Déclenché par | Agrégat | Ce qu'il change | Publié sur `file-attente.evenements` ? |
|---|---|---|---|---|---|
| 1 | `VenteProgrammee` | L'organisateur fixe la date d'ouverture d'un spectacle | Spectacle (catalogue) | La salle d'attente de cette vente peut s'ouvrir | Non : `catalogue.evenements` |
| 2 | `AcheteurAuthentifie` | L'acheteur se connecte | — (Keycloak, sous-domaine générique) | L'acheteur a un jeton d'accès OIDC | Non : interne à Keycloak |
| 3 | `AcheteurEntreEnSalleAttente` | L'acheteur rejoint avant l'ouverture | FileAttente | Il attend sans position définitive | Oui |
| 4 | `VenteOuverte` | L'heure d'ouverture est atteinte | FileAttente | La salle d'attente est rangée en tête de file, l'admission commence | Oui |
| 5 | `AcheteurEntreDansLaFile` | L'acheteur rejoint après l'ouverture, ou la salle d'attente est rangée | FileAttente | Il reçoit une position définitive | Oui |
| 6 | `EntreeEnDoubleRamenee` | Le même compte rejoint une seconde fois (onglet, robot) | FileAttente | Rien : il reçoit sa position existante (Q13) | Oui, pour l'analytique et la sécurité |
| 7 | `AcheteurAdmis` | La politique d'admission prend le lot suivant | FileAttente | L'acheteur quitte la file | Oui |
| 8 | `JetonAdmissionEmis` | Suit immédiatement l'admission | FileAttente | L'acheteur peut réserver pendant une durée limitée | Non : le jeton est remis à l'acheteur, pas diffusé |
| 9 | `JetonAdmissionExpire` | Le jeton n'a pas servi à temps | FileAttente | Sa place dans le débit d'admission est rendue | Oui |
| 10 | `AcheteurAAbandonne` | L'acheteur ferme la page (plus de signe de vie) | FileAttente | Sa position est libérée | Oui |
| 11 | `JetonAdmissionRefuse` | Jeton expiré, falsifié ou émis pour un autre compte | Passerelle ou Réservation | Rien n'est réservé (Q12, Q13) | Non : métrique et journal de sécurité |
| 12 | `FileFermee` | Le stock est épuisé (événement publié par la réservation) | FileAttente | Les acheteurs restants sont prévenus, plus d'admission | Non : la file se ferme à la lecture de `StockEpuise`, aucun autre service n'a besoin de le savoir |

## Règles que l'agrégat FileAttente protège

L'agrégat est une frontière de cohérence : ces règles sont vérifiées à chaque commande, dans une seule opération atomique.

1. Un compte a au plus une position par vente (Q13).
2. Après l'ouverture, les positions suivent l'ordre d'arrivée (Q12).
3. On n'admet personne avant l'ouverture, ni après la fermeture.
4. On n'admet pas plus de N acheteurs par seconde (point de sensibilité de l'ADR 0005).

## Points chauds à trancher

| # | Question | Qui tranche | Où |
|---|---|---|---|
| H1 | Les acheteurs arrivés avant l'ouverture sont-ils rangés par ordre d'arrivée ou tirés au sort ? Le tirage évite de récompenser les robots qui arrivent les premiers | Basma | ADR File d'attente |
| H2 | Valeur du débit d'admission N | Basma, avec la capacité mesurée par Siham | ADR File d'attente, test k6 |
| H3 | Nom et contenu de l'événement « stock épuisé » publié par la réservation | Siham | **Traité** : `StockEpuise` ([contrat](../../contrats/reservation/StockEpuise.v1.schema.json)), lu par la file qui se ferme |
| H4 | Le jeton d'admission est-il vérifié par la passerelle, par la réservation, ou les deux (défense en profondeur) ? | Basma et Siham | ADR Sécurité |
