# Event Storming — Plateforme : analytique et incidents

Partie rédigée par Mariam, à assembler en séance de mise en commun avec celles de Basma ([accès](event-storming-acces.md)) et de Siham (de la réservation au billet émis). L'assemblage final est fait par Siham.

Deux flux : les événements de vente que l'analytique consomme pour le tableau de bord de l'organisateur ([ADR 0007](../adr/0007-traitement-flux-analytique.md)), puis le parcours d'un incident, de la panne au post-mortem ([section 8](../arc42/08-concepts-transverses.md#slo-et-budgets-derreur)). Même notation que la partie accès : orange pour les événements, bleu pour les commandes, jaune pâle pour les acteurs, jaune pour les agrégats, lilas pour les politiques, rose pour les systèmes externes, vert pour les vues, rouge pour les points chauds.

## Flux 1 : du fait de vente au tableau de bord

```mermaid
flowchart LR
  classDef evt fill:#ffb74d,stroke:#e65100,color:#000
  classDef cmd fill:#64b5f6,stroke:#0d47a1,color:#000
  classDef act fill:#fff9c4,stroke:#f9a825,color:#000
  classDef agg fill:#ffee58,stroke:#f57f17,color:#000
  classDef pol fill:#ce93d8,stroke:#4a148c,color:#000
  classDef vue fill:#a5d6a7,stroke:#1b5e20,color:#000
  classDef hot fill:#ef5350,stroke:#b71c1c,color:#fff

  subgraph AUTRES[Événements publiés par les autres contextes]
    E1[VenteProgrammee · catalogue]:::evt
    E2[AcheteurEntreDansLaFile · file]:::evt
    E3[EntreeEnDoubleRamenee · file]:::evt
    E4[AcheteurAdmis · file]:::evt
    E5[VenteConfirmee · réservation]:::evt
  end

  subgraph ANA[Analytique temps réel]
    P1[Dès qu'un lot arrive : appliquer les nouveaux événements en une transaction]:::pol --> C1[Traiter le lot]:::cmd --> A1[Tableau du spectacle]:::agg
    A1 --> E6[SpectacleSuivi]:::evt
    A1 --> E7[VenteComptee]:::evt
    A1 --> E8[MouvementFileCompte]:::evt
    A1 --> E9[EvenementDejaTraiteIgnore]:::evt
    A1 --> E10[EvenementRejete]:::evt
    P2[Dès que le tableau change : le pousser aux organisateurs connectés]:::pol --> E11[TableauDiffuse]:::evt
    H5{{Une vente peut-elle être annulée après VenteConfirmee ?}}:::hot
    H6{{Abandons et jetons expirés non publiés : attente surestimée}}:::hot
  end

  ORG([Organisateur]):::act --> C2[Suivre ma vente]:::cmd --> V1[/Tableau de bord en direct/]:::vue

  E1 --> P1
  E2 --> P1
  E3 --> P1
  E4 --> P1
  E5 --> P1
  E6 --> P2
  E7 --> P2
  E8 --> P2
  E11 --> V1
  V1 --> ORG
```

### Les événements, dans l'ordre du temps

| # | Événement | Déclenché par | Agrégat | Ce qu'il change | Publié ? |
|---|---|---|---|---|---|
| 1 | `VenteProgrammee` | L'organisateur programme un spectacle | Spectacle (catalogue) | L'analytique note l'organisateur et le titre du spectacle | Oui, par le catalogue, sur `catalogue.evenements` |
| 2 | `SpectacleSuivi` | Suit `VenteProgrammee` | Tableau du spectacle | Le spectacle apparaît dans « Mes ventes » de son organisateur, et lui seul peut lire son tableau | Non : ligne de la table `spectacle` |
| 3 | `AcheteurEntreDansLaFile` | L'acheteur obtient une position | FileAttente (accès) | Une entrée de plus pour la minute | Oui, par la file, sur `file-attente.evenements` |
| 4 | `EntreeEnDoubleRamenee` | Le même compte rejoint une seconde fois | FileAttente (accès) | Une entrée en double de plus pour la minute | Oui, par la file |
| 5 | `AcheteurAdmis` | La politique d'admission prend le lot suivant | FileAttente (accès) | Une admission de plus pour la minute | Oui, par la file |
| 6 | `MouvementFileCompte` | Suit 3, 4 ou 5 | Tableau du spectacle | Entrées, doublons, admissions et acheteurs en attente (entrées moins admissions) à jour | Non : agrégat en base |
| 7 | `VenteConfirmee` | Le paiement d'une réservation est accepté | Réservation (vente) | Les places sont vendues | Oui, par la réservation, sur `reservation.evenements` |
| 8 | `VenteComptee` | Suit `VenteConfirmee` | Tableau du spectacle | Places et chiffre d'affaires, par catégorie et par minute | Non : agrégat en base, et métrique du délai (Q6) |
| 9 | `EvenementDejaTraiteIgnore` | Un événement relu après une panne ou un rejeu | Tableau du spectacle | Rien : son identifiant est déjà dans `evenement_traite` (Q9) | Non : métrique, motif `deja_traite` |
| 10 | `EvenementRejete` | Un message illisible ou incomplet | Tableau du spectacle | Rien : le message est gardé dans `evenement_rejete`, la partition avance | Non : métrique, motif `rejete` |
| 11 | `TableauDiffuse` | Le tableau d'un spectacle a changé | Tableau du spectacle | Les organisateurs qui suivent ce spectacle reçoivent le nouveau tableau | Non : événement SSE `tableau` |

### Règles que l'agrégat Tableau du spectacle protège

1. Un événement n'est compté qu'une fois, même relu après une panne : identifiant noté dans la même transaction que les agrégats, offset validé après (Q9).
2. Un message illisible ne bloque jamais la lecture des suivants.
3. Seul l'organisateur du spectacle lit son tableau ; un autre compte reçoit 404, comme si le spectacle n'existait pas.
4. Aucune donnée personnelle n'est gardée : des événements de la file, seuls le spectacle et l'heure comptent (ni compte, ni rang).

## Flux 2 : d'une panne au post-mortem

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

  PANNE[Panne : service arrêté, prestataire indisponible]:::ext --> E1[ServiceArrete]:::evt

  subgraph OBS[Observabilité]
    A1[Règles d'alerte versionnées]:::agg
    A1 -.-> P1
    A1 -.-> P2
    A1 -.-> P3
    P1[Dès qu'un service n'envoie plus de métriques depuis 30 s]:::pol --> E2[ServiceDevenuMuet]:::evt
    P2[Dès que plus de 1 % des requêtes d'une route sont en 5xx pendant 20 s]:::pol --> E3[TauxErreurAuDessusDuSLO]:::evt
    P3[Dès que le budget de l'heure serait épuisé en 6 min]:::pol --> E4[BudgetConsommeTropVite]:::evt
    E2 --> E5[AlerteDeclenchee]:::evt
    E3 --> E5
    E4 --> E5
    A1 -.-> P5
    P5[Dès que l'application web ne répond plus en 2xx depuis 20 s]:::pol --> E10[ApplicationWebInjoignable]:::evt
    E10 --> E5
    E5 --> P6[Dès qu'une alerte se déclenche ou se résout : courriel à l'équipe]:::pol
  end

  EXP([Équipe d'exploitation]):::act --> C1[Diagnostiquer]:::cmd --> V1[/Tableau de bord, trace en erreur dans Tempo, journaux/]:::vue
  C2[Redémarrer ou corriger le service]:::cmd --> E6[ServiceRetabli]:::evt --> E7[AlerteResolue]:::evt
  P4[Dès que le budget d'erreur est épuisé : geler les fusions sauf corrections]:::pol --> C3[Rédiger le post-mortem]:::cmd --> E8[PostMortemPublie]:::evt --> E9[ActionCorrectiveOuverte]:::evt

  E1 --> P1
  E1 --> P2
  E1 --> P3
  E5 --> EXP
  V1 --> C2
  E5 --> P4
```

### Les événements, dans l'ordre du temps

| # | Événement | Déclenché par | Ce qu'il change | Où on le voit |
|---|---|---|---|---|
| 1 | `ServiceArrete` | Panne injectée (`docker kill`), plantage, prestataire de paiement indisponible | Les requêtes vers ce service échouent | Rien encore : c'est le stimulus de Q7 et de Q8 |
| 2 | `ServiceDevenuMuet` | Plus aucune métrique du service depuis 30 s | Le service arrêté est nommé | Alerte « Service muet depuis plus de 30 s » |
| 3 | `TauxErreurAuDessusDuSLO` | Plus de 1 % de 5xx sur une route de la passerelle pendant 20 s | Le SLO de disponibilité est menacé, la route en faute est nommée | Alerte « Erreurs serveur au-dessus du SLO, par service » |
| 4 | `BudgetConsommeTropVite` | Taux de consommation au-dessus de 10 sur 5 min et sur 1 min | Le budget d'erreur de l'heure serait épuisé en 6 min | Alerte « Budget d'erreur de la passerelle consommé trop vite » |
| 5 | `AlerteDeclenchee` | Une des règles ci-dessus, ou la latence p95 (plus de 1 s pendant 1 min), ou le délai de l'analytique (plus de 4 s pendant 30 s) | L'équipe sait quel service regarder : en moins d'une minute pour Q8 | Grafana, page des alertes |
| 6 | `ServiceRetabli` | Le service redémarre ou est corrigé | Les requêtes repassent ; l'analytique rattrape son retard sans compter deux fois (Q9) | Tableau de bord « Vente en direct » |
| 7 | `AlerteResolue` | La condition de l'alerte n'est plus vraie | Fin de l'incident | Grafana, page des alertes |
| 8 | `PostMortemPublie` | Budget d'erreur épuisé, ou panne notable | Chronologie, cause racine, impact sur les SLO, actions | [`docs/post-mortem/`](../post-mortem/README.md) |
| 9 | `ActionCorrectiveOuverte` | Chaque action du post-mortem | Une PR avec un responsable, suivie jusqu'à « Fait » | Tableau des actions du post-mortem |

### Règles que tient la plateforme

1. Une alerte nomme le service en faute, pas seulement le symptôme : par exemple, les 502 de la passerelle sont rangées sous le service appelé.
2. Les alertes, les tableaux de bord et les SLO sont versionnés dans le dépôt ([`observabilite/grafana/`](../../observabilite/grafana)) : pas de réglage fait à la main dans Grafana.
3. Un post-mortem est sans reproche : il cherche ce qui a laissé la panne se propager, pas qui s'est trompé.

## Points chauds à trancher

Numérotés à la suite de ceux de la partie accès (H1 à H4).

| # | Question | Qui tranche | Où |
|---|---|---|---|
| H5 | Une vente peut-elle être annulée ou remboursée après `VenteConfirmee` ? Si oui, il faut un événement que l'analytique retranche, sinon le chiffre d'affaires est faux | Siham, avec Mariam | Contrat dans `contrats/reservation/`, ADR de la saga. **Traité** : non, une vente confirmée n'est ni annulée ni remboursée dans cette version ; aucun événement à retrancher. Seul cas limite : un paiement accepté après l'expiration, ni confirmé ni publié (dette D18) |
| H6 | `AcheteurAAbandonne` et `JetonAdmissionExpire` ne sont pas publiés : « acheteurs en attente » (entrées moins admissions) compte encore ceux qui sont partis | Basma, avec Mariam | Contrats dans `contrats/file-attente/`, ADR 0010 |
| H7 | Les alertes n'ont aucun canal de notification : en local, elles ne se voient que dans Grafana. Faut-il un point de contact (courriel, webhook) pour la démonstration ? | Mariam | Section 8, alertes. **Traité (#67)** : chaque alerte part par courriel vers Mailpit, au déclenchement et à la résolution |
| H8 | L'application web n'envoie aucune métrique : son arrêt ne déclenche pas « Service muet » | Mariam, avec Basma | Section 8, alertes. **Traité (#67)** : le collecteur interroge l'application web toutes les 10 s, alerte « Application web injoignable » |
