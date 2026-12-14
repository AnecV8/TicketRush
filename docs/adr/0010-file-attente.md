# ADR 0010 — File d'attente dans Redis, tirage au sort avant l'ouverture, admission à débit fixe

Statut : Accepté

Date : 2026-12-12

Scénario(s) de qualité concerné(s) : Q2, Q4, Q12, Q13

## Contexte
À l'ouverture d'une vente, 50 000 acheteurs arrivent en une minute pour 5 000 places (Q4). Si tous réservaient en même temps, la réservation saturerait (Q2). La file d'attente est le contrôle d'admission décidé dans l'[ADR 0005](0005-style-architectural.md) : elle laisse entrer les acheteurs dans la réservation à un débit qu'elle supporte.

Elle doit aussi être équitable : admettre dans l'ordre d'arrivée (Q12), ne donner qu'une place dans la file à un même compte, et refuser les jetons d'admission falsifiés ou présentés par un autre compte (Q13). Deux questions restaient ouvertes dans l'[Event Storming](../domaine/event-storming-acces.md) : l'ordre des acheteurs arrivés avant l'ouverture (H1) et le débit d'admission (H2). Le jeton d'admission est fixé par l'[ADR 0006](0006-securite-oidc-jetons-signes.md).

## Décision
**Stockage : Redis**, déjà dans la stack ([ADR 0003](0003-stack-technique.md)). Une file par vente est un ensemble trié (*sorted set*) : le membre est le compte de l'acheteur (`sub` de son jeton), le score son rang. La position se lit en une commande (`ZRANK`), en mémoire, ce qui tient le pic de Q4.

**Entrée :**
- Un compte n'a qu'une place dans la file : une deuxième entrée renvoie la même position (Q13).
- La salle d'attente ouvre 15 minutes avant la vente. Les acheteurs arrivés pendant ces 15 minutes sont **tirés au sort** à l'ouverture (H1) : arriver en premier ne sert à rien, ce qui retire l'avantage des robots.
- Après l'ouverture, le rang est l'**ordre d'arrivée**, donné par un compteur Redis (`INCR`) : deux acheteurs à 100 ms d'écart sont admis dans cet ordre (Q12).

**Admission :**
- Chaque seconde, la file admet les **N premiers** (H2). Un verrou Redis, tenu pendant tout le tour et rendu à la fin par l'instance qui l'a pris (10 s au plus si elle s'arrête), fait qu'une seule instance admet à la fois pour une vente : avec un verrou plus court que le tour, deux tours admettaient les mêmes acheteurs (test Q12). Le jeton de chaque admis est enregistré avant qu'il soit retiré de la file : il n'est jamais ni dans la file ni admis. N est un paramètre de configuration, fixé à partir de la capacité de la réservation mesurée par Sihem, puis vérifié par le test k6.
- Un acheteur admis reçoit un **jeton d'admission** (ADR 0006) : un JWT signé ES256 par la clé privée de la file, qui contient son compte, la vente, un identifiant unique et une expiration à 10 minutes.
- Le temps d'attente affiché vaut `position / N` secondes.

La file apprend l'existence d'une vente et son heure d'ouverture par l'événement `VenteProgrammee` du catalogue ([carte de contexte](../domaine/carte-de-contexte.md), R2).

**Événements publiés** sur `file-attente.evenements` (R6, pour l'analytique) : `AcheteurEntreDansLaFile` (avec son rang), `EntreeEnDoubleRamenee` et `AcheteurAdmis` (avec son rang), décrits dans [l'Event Storming](../domaine/event-storming-acces.md). Leurs contrats sont dans [`contrats/file-attente/`](../../contrats/file-attente/). Clé = `spectacleId`, pour garder l'ordre d'une vente. L'envoi est **direct**, juste après l'écriture dans Redis, et confié à un fil d'envoi séparé : ni la requête de l'acheteur ni le tour d'admission n'attendent Redpanda, même s'il est injoignable. Le topic garde ses messages 7 jours, de quoi couvrir la vente et son analyse ([ADR 0007](0007-traitement-flux-analytique.md)).

## Alternatives écartées
- **Ordre d'arrivée dès l'ouverture de la salle d'attente** : récompense les robots, qui arrivent toujours les premiers (H1).
- **Tirage au sort pour tout le monde** : contredit Q12 après l'ouverture, et un acheteur ne comprend pas pourquoi un autre arrivé après lui passe devant.
- **File dans PostgreSQL** : 50 000 écritures et des lectures de position répétées dans la minute, sur l'instance partagée avec la réservation (Q2).
- **Pas de file, limiter seulement le débit à la passerelle** : les acheteurs refusés réessaient au hasard, sans ordre ni position affichée (Q4, Q12).
- **Boîte d'envoi comme le catalogue ([ADR 0009](0009-boite-envoi-catalogue.md))** : la file n'a pas de base PostgreSQL, et Redis ne partage pas de transaction avec Redpanda. Il faudrait une boîte d'envoi dans Redis et un relais : trop de complexité pour des événements qui servent aux statistiques, pas à l'argent.

## Conséquences
- **+** La réservation reçoit environ N nouveaux acheteurs par seconde (Q2). Avec plusieurs instances décalées, deux tours peuvent tomber dans la même seconde : le débit reste borné, mais pas strictement à N.
- **+** L'ordre est vérifiable : les événements d'entrée et d'admission portent le rang de l'acheteur, Q12 se mesure en les comparant.
- **+** Un compte égale une position (Q13), et un jeton d'admission ne se fabrique pas sans la clé privée de la file.
- **−** Redis tourne sans persistance en local : s'il redémarre pendant la vente, la file est perdue et les acheteurs doivent revenir.
- **−** Si Redpanda est indisponible, les événements de cette période sont perdus (journalisés, pas renvoyés) : l'acheteur garde sa place, mais l'analytique sous-compte et la vérification de Q12 est incomplète pour cette période.
- **−** Les abandons (`AcheteurAAbandonne`) ne sont pas détectés : un acheteur qui a fermé la page est quand même admis et occupe une des N places du tour. Avec beaucoup d'abandons, le débit réel baisse (risque R3).
- **−** Un acheteur qui ouvre plusieurs comptes a plusieurs places : la file ne le voit pas (limite de Q13, à traiter avec l'anti-robots).
- **Point de sensibilité** : N. Trop haut, la réservation sature (Q2) ; trop bas, l'attente s'allonge et des places restent invendues (risque R3 de la section 11).
