# ADR 0007 — Traitement de flux : consommateur Spring Kafka idempotent, agrégats dans PostgreSQL, tableau de bord en SSE

Statut : Proposé

Date : 2026-12-12

Scénario(s) de qualité concerné(s) : Q2, Q6, Q8, Q9, Q10

## Contexte
Pendant la mise en vente, le module Analytique temps réel montre à l'organisateur les places vendues, le chiffre d'affaires et l'état de la file d'attente.
Il ne publie rien : il consomme trois topics Redpanda ([ADR 0001](0001-broker-evenements.md), [ADR 0004](0004-decoupage-services.md)), selon la [carte de contexte](../domaine/carte-de-contexte.md) :

- **R5** : `reservation.evenements`, dont [`VenteConfirmee`](../../contrats/reservation/VenteConfirmee.v1.schema.json) (spectacle, places avec leur catégorie et leur prix, montant total). Au plus 5 000 places vendues, donc au plus 5 000 ventes par mise en vente.
- **R6** : `file-attente.evenements` : [`AcheteurEntreDansLaFile`](../../contrats/file-attente/AcheteurEntreDansLaFile.v1.schema.json), [`EntreeEnDoubleRamenee`](../../contrats/file-attente/EntreeEnDoubleRamenee.v1.schema.json) et [`AcheteurAdmis`](../../contrats/file-attente/AcheteurAdmis.v1.schema.json). La file ne détecte pas les abandons ([ADR 0010](0010-file-attente.md)). Au moins 50 000 entrées, puis autant d'admissions, presque toutes dans les premières minutes : c'est ce topic qui fait le volume.
- **R9** : `catalogue.evenements`, dont [`VenteProgrammee`](../../contrats/catalogue/VenteProgrammee.v1.schema.json) (spectacle, organisateur, ouverture de la vente, places). Un message par vente programmée, des jours avant l'ouverture : un volume négligeable, mais jusqu'à 850 Ko par message. L'analytique n'en garde que ce qu'il faut pour savoir à qui appartient chaque spectacle.

Trois scénarios fixent les exigences ([section 10](../arc42/10-qualite.md)) :

- **Q6** : une vente confirmée est visible sur le tableau de bord de l'organisateur en moins de 5 s au p95, pendant le pic.
- **Q9** : après une panne, l'analytique rattrape son retard depuis Redpanda, et ses compteurs sont identiques à ceux de la réservation.
- **Q2** : l'analytique ne doit pas ralentir la vente, alors qu'elle partage le poste et l'unique instance PostgreSQL avec la réservation ([ADR 0004](0004-decoupage-services.md)).

La livraison est « au moins une fois » : un même événement peut arriver deux fois, et le consommateur l'écarte grâce à son `id` ([section 8](../arc42/08-concepts-transverses.md)).
Comme les autres, le service est sans état en mémoire ([ADR 0005](0005-style-architectural.md)) et construit à partir du gabarit de service, avec une mémoire limitée à 512 Mo ([ADR 0003](0003-stack-technique.md)).

## Décision
Le service `analytique` est un consommateur Spring Kafka simple : il tient ses agrégats dans son propre schéma PostgreSQL et les pousse au tableau de bord par Server-Sent Events (SSE), à travers la passerelle.

### 1. Consommation par lots, idempotente
- Un groupe de consommateurs `analytique` lit les trois topics, depuis le début la première fois (`auto.offset.reset=earliest`).
- Les messages sont traités par lots (écouteur par lot de Spring Kafka), et chaque lot dans une seule transaction PostgreSQL :
    1. insérer les `id` des événements dans la table `evenement_traite` (clé primaire), en ignorant ceux qui y sont déjà (`ON CONFLICT DO NOTHING`) ;
    2. appliquer aux agrégats seulement les événements qui viennent d'être insérés ;
    3. valider la transaction, puis seulement valider l'offset dans Redpanda.
- Si le service tombe entre la transaction et l'offset, le lot est relu au redémarrage et tous ses `id` sont déjà connus : rien n'est compté deux fois. Les compteurs ont l'effet d'un traitement « exactement une fois », sans transaction Kafka.
- Seuls les types utiles sont traités : `VenteConfirmee`, `VenteProgrammee`, et les entrées, entrées en double et admissions de la file. Les autres types et les champs inconnus sont ignorés ([section 8](../arc42/08-concepts-transverses.md)).
- Un événement illisible ou non conforme à son contrat est rangé, avec son contenu brut, dans la table `evenement_rejete` et journalisé en `ERROR` : il ne bloque pas la partition, et l'écart reste visible.
- Pour la file, l'analytique ne lit que le spectacle et l'heure : le compte de l'acheteur et son rang ne lui servent pas, elle ne les garde donc pas.

### 2. État : des sommes par spectacle, datées par l'événement
- Les agrégats sont des sommes par spectacle : places vendues et chiffre d'affaires par catégorie, ventes par minute, et entrées, entrées en double et admissions par minute. Le tableau affiche les acheteurs encore en attente : entrées moins admissions.
- Une somme ne dépend pas de l'ordre de lecture : après un rejeu, peu importe que deux partitions soient relues dans un autre ordre.
- La minute d'une vente est celle du champ `time` de l'enveloppe (heure du fait métier), pas l'heure de traitement : un rejeu redonne exactement les mêmes courbes (Q9).
- `VenteProgrammee` alimente une table `spectacle` (identifiant, organisateur, titre), écrite par `INSERT … ON CONFLICT DO UPDATE` : la relire ne change rien. Les places et les prix n'y sont pas copiés, ils arrivent avec chaque `VenteConfirmee`.
- L'ordre entre les topics n'a pas d'importance : les sommes sont rangées par spectacle même si sa `VenteProgrammee` n'est pas encore lue, et la table `spectacle` ne sert qu'au contrôle d'accès du tableau de bord et à l'affichage du titre.
- Le schéma `analytique` a son propre utilisateur PostgreSQL, propriétaire de ce schéma seulement ([ADR 0004](0004-decoupage-services.md)).

### 3. Rejeu depuis Redpanda (Q9)
- **Redémarrage après une panne** : le groupe reprend à son dernier offset validé, et les événements relus sont écartés par leur `id`.
- **Reconstruction complète** (erreur dans un calcul, nouvel indicateur) : service arrêté, on vide les tables d'agrégats, `evenement_traite` et `evenement_rejete`, mais pas la table `spectacle`, on remet le groupe au début (`rpk group seek analytique --to start`) et on relance le service, qui relit tout.
- La table `spectacle` est gardée parce qu'une vente est programmée longtemps avant d'être reconstruite : `catalogue.evenements` peut ne plus contenir sa `VenteProgrammee`.
- La rétention de `reservation.evenements` et de `file-attente.evenements`, fixée à leur création, doit couvrir toute la vente et son analyse : sinon, une reconstruction complète perd le début de la vente.
- Vérification de Q9 : pendant le test de charge, on arrête le conteneur `analytique`, on le relance, on attend que son retard revienne à zéro (`rpk group describe analytique`), puis un script compare les places vendues par spectacle avec celles de la base de la réservation.

### 4. Tableau de bord : SSE à travers la passerelle
- L'application web ouvre un flux SSE par spectacle suivi, en passant par la passerelle comme tout appel à l'API ([ADR 0006](0006-securite-oidc-jetons-signes.md)).
- Le jeton d'accès part dans l'en-tête `Authorization`, jamais dans l'URL, qui finit dans les journaux. L'API `EventSource` du navigateur ne permet pas d'ajouter cet en-tête : le frontend lit donc le flux avec `fetch`.
- Le service vérifie le rôle `organisateur`, puis que le compte du jeton (`sub`) est l'organisateur du spectacle dans la table `spectacle` : sinon, il répond 404, sans dire si le spectacle existe. Un spectacle dont la `VenteProgrammee` n'est pas encore lue donne aussi 404.
- Il ferme le flux à l'expiration du jeton (`exp`) : le frontend le rouvre avec le jeton renouvelé, et une connexion ne survit jamais à son jeton.
- Chaque message est un instantané complet des agrégats du spectacle, pas un incrément : après une coupure, le premier message suffit à remettre l'écran à jour.
- Chaque seconde, chaque instance relit dans PostgreSQL les agrégats des spectacles que ses clients suivent, et n'envoie un message que s'ils ont changé. Aucune instance ne garde d'état propre : n'importe laquelle peut servir n'importe quel flux.
- La passerelle transmet la réponse au fil de l'eau, sans la mettre en mémoire tampon ni la couper : vérifié sans réglage particulier.

### 5. Mesure de Q6
- Pour chaque `VenteConfirmee` comptée, le service enregistre le délai entre son champ `time` et la validation de la transaction qui la compte, dans l'histogramme `ticketrush.analytique.vente.delai` (en secondes, sans attribut).
- L'envoi SSE ajoute au plus 1 s, et l'affichage dans le navigateur est négligeable en local : Q6 est tenu si le p95 de cet histogramme reste sous 4 s, ce que montre un panneau du tableau de bord Grafana.
- Budget du délai au p95 :

| Étape                                       | Budget                                    |
|---------------------------------------------|-------------------------------------------|
| Relais de l'outbox et transit dans Redpanda | 500 ms au plus : relais toutes les 500 ms ([ADR 0014](0014-saga-paiement.md)) |
| Attente du lot (`fetch.max.wait.ms`)        | 500 ms au plus                            |
| Transaction PostgreSQL du lot               | Quelques dizaines de millisecondes        |
| Envoi SSE                                   | 1 s au plus                               |

- Le compteur `ticketrush.analytique.evenements.ignores`, avec le motif (`deja_traite`, `non_utilise`, `rejete`) comme seul attribut, montre les doublons écartés pendant la démonstration de Q9.
- Le retard du groupe `analytique` se lit avec `rpk group describe analytique`. Pour un lot, l'agent OpenTelemetry crée une trace reliée aux traces des producteurs par des liens (Q8).

## Alternatives écartées
- **Kafka Streams** (agrégats dans des magasins d'état locaux, traitement « exactement une fois » intégré) : la référence du traitement de flux, avec fenêtres et jointures. Écarté parce que l'état vit sur le disque de chaque instance (RocksDB) et dans des topics internes, contre la règle « sans état » de l'[ADR 0005](0005-style-architectural.md) ; parce que les messages ont pour clé `reservationId` ([section 8](../arc42/08-concepts-transverses.md)), si bien que compter par spectacle ajoute un topic de repartitionnement sur un broker à un seul nœud (dette D4) ; parce que RocksDB consomme de la mémoire hors du tas Java, difficile à tenir sous 512 Mo ; et parce que lire les agrégats pour le tableau de bord demande des requêtes entre instances. Des sommes par spectacle n'ont besoin de rien de tout cela. Ce serait le bon choix pour des fenêtres glissantes ou des jointures entre flux.
- **Agrégats dans Redis** (`INCRBY` et un ensemble des `id` traités) : très rapide, mais Redis tourne sans persistance ([section 7](../arc42/07-vue-deploiement.md)) : un redémarrage efface les compteurs et impose une reconstruction complète. L'`id` et le compteur doivent être écrits ensemble par un script Lua. Et Redis porte déjà la file d'attente et les blocages de places au pic, au moment même où l'analytique reçoit le plus d'événements (même argument que l'[ADR 0001](0001-broker-evenements.md)).
- **Pas de service : une métrique OpenTelemetry et Grafana** (la réservation compte ses ventes dans un compteur `ticketrush.*`) : aucun code d'analytique, mais une métrique n'est pas un registre exact. Elle repart de zéro au redémarrage d'une instance, elle est envoyée toutes les 60 s par défaut (Q6), elle disparaît avec le conteneur d'observabilité (dette D3) et ne se rejoue pas (Q9). Grafana reste l'outil de l'équipe ; le tableau de bord de l'organisateur est une fonction du produit, derrière Keycloak.
- **Base dédiée à l'analytique** (TimescaleDB, ClickHouse) : faite pour les séries temporelles, mais un conteneur de plus sur le poste du test de charge (contrainte T2), pour quelques centaines de milliers d'événements par vente.
- **Lecture directe de la base de la réservation** (vue matérialisée, capture des changements) : interdite par l'[ADR 0004](0004-decoupage-services.md), et la file d'attente n'a pas de base relationnelle.
- **WebSocket** au lieu de SSE : une communication dans les deux sens, dont le tableau de bord n'a pas besoin ; elle demande à la passerelle de gérer le changement de protocole, et un format de messages à écrire.
- **Interrogation périodique** (une requête du frontend toutes les 2 s) : la plus simple, mais elle ajoute jusqu'à 2 s au délai de Q6, et une requête par organisateur et par intervalle.

## Conséquences
- **+** Les compteurs restent exacts malgré la livraison au moins une fois : l'`id` et l'agrégat sont écrits dans la même transaction, et l'offset après (Q9).
- **+** Un rejeu, partiel ou complet, redonne les mêmes chiffres : des sommes indépendantes de l'ordre, et des minutes datées par l'événement (Q9).
- **+** Rien de nouveau dans la stack : Spring Kafka, PostgreSQL et le gabarit de service, sans topic interne ni conteneur d'infrastructure de plus (contraintes T2 et G2).
- **+** Un organisateur ne voit que ses propres spectacles, vérifié dans le service à partir de sa copie, sans appel au catalogue ([ADR 0004](0004-decoupage-services.md)).
- **+** L'analytique ne demande rien aux producteurs : elle ignore ce qu'elle n'utilise pas, et un nouvel indicateur se construit en rejouant le flux (Q10).
- **+** Q6 se lit dans Grafana, et le retard du groupe avec `rpk` : en soutenance, on voit si l'analytique suit la vente ou rattrape son retard (Q8).
- **−** L'analytique écrit dans l'instance PostgreSQL de la réservation pendant le pic : les lots réduisent le nombre de transactions, mais la charge reste partagée (Q2). Raccourci inscrit au registre de la dette (D11 de la [section 11](../arc42/11-risques-dette.md)).
- **−** La table `evenement_traite` grandit d'une ligne par événement, de l'ordre de 100 000 par vente : elle se purge en même temps que les topics.
- **−** Redpanda n'a pas de volume en local : après `docker compose down`, les topics repartent vides et une reconstruction complète n'est plus possible. Les agrégats, eux, restent dans le volume PostgreSQL.
- **−** Le frontend ne peut pas utiliser `EventSource`, et la passerelle doit accepter des réponses longues.
- **−** La passerelle n'utilise plus les threads virtuels ([ADR 0008](0008-technologie-passerelle.md)) : chaque flux ouvert y occupe un thread de Tomcat (200 par défaut) jusqu'à l'expiration du jeton, 5 minutes au plus. Sans effet avec quelques organisateurs ; à revoir si les flux se comptent par centaines.
- **−** La file d'attente publie ses événements sans outbox : un événement qu'elle n'a pas pu publier, par exemple pendant une panne de Redpanda, est perdu. Les chiffres de la file sont donc des minimums, et « en attente » peut être faussé ; les ventes, elles, restent exactes (Q9 ne porte que sur elles).
- **−** La table `spectacle` est une copie : un changement d'organisateur ou de titre n'y arrive que si le catalogue publie un événement pour le dire, ce qui n'existe pas encore.
- **−** Pas de fenêtre glissante ni de jointure entre flux : un indicateur qui en demanderait une remettrait Kafka Streams en question.
- **Point de sensibilité** : la taille et l'attente des lots (`max.poll.records`, `fetch.max.wait.ms`), avec la période d'envoi SSE. Des lots plus gros ou plus espacés soulagent PostgreSQL, donc la réservation (Q2), mais allongent le délai d'affichage (Q6) ; des lots plus petits font l'inverse. On part des valeurs par défaut du client Kafka (500 messages, 500 ms), puis le test de charge k6 les ajuste en suivant `ticketrush.analytique.vente.delai` et le p95 de la réservation.