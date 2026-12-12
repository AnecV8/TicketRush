# ADR 0009 — Publier VenteProgrammee par une boîte d'envoi (outbox)

Statut : Proposé

Date : 2026-12-12

Scénario(s) de qualité concerné(s) : Q4, Q8

## Contexte
Quand l'organisateur programme une vente, le catalogue enregistre le spectacle dans PostgreSQL et publie `VenteProgrammee` sur Redpanda ([section 8](../arc42/08-concepts-transverses.md)). La file d'attente en a besoin pour ouvrir la salle d'attente, la réservation pour connaître les places ([carte de contexte](../domaine/carte-de-contexte.md), R1 et R2).

Écrire en base puis publier sont deux opérations séparées : si Redpanda est indisponible, ou si le service s'arrête entre les deux, le spectacle existe mais la file d'attente ne s'ouvre jamais, et Q4 ne peut pas avoir lieu. C'est le problème de la « double écriture » vu en cours.

## Décision
Le catalogue utilise le pattern **boîte d'envoi** (*transactional outbox*) :

1. Dans la même transaction, il enregistre le spectacle et écrit l'événement dans la table `boite_envoi`.
2. Un relais, toutes les 500 ms, lit les événements non publiés, les envoie à Redpanda et les marque publiés une fois l'envoi confirmé.
3. La table garde aussi le `traceparent` de la requête d'origine : le relais publie dans ce contexte, et la trace « programmer une vente » continue jusqu'aux consommateurs (section 8, Q8).

La livraison est « au moins une fois » : un événement peut être publié deux fois (arrêt entre l'envoi et le marquage). Les consommateurs l'écartent grâce à son `id`, comme le prévoit la section 8.

## Alternatives écartées
- **Publier directement après l'enregistrement** : simple, mais un événement peut se perdre (le problème décrit plus haut).
- **Publier d'abord, enregistrer ensuite** : l'inverse est aussi faux, un événement peut annoncer un spectacle qui n'existe pas.
- **Transaction distribuée entre PostgreSQL et Redpanda** : Redpanda ne participe pas à une transaction de la base ; c'est justement ce que la saga et la boîte d'envoi du cours permettent d'éviter.

## Conséquences
- **+** Aucun événement perdu : si Redpanda est en panne, l'événement attend dans la table et part dès son retour, et la vente s'ouvre bien (Q4).
- **+** La programmation ne dépend pas de la disponibilité de Redpanda.
- **+** Une seule trace de la requête de l'organisateur jusqu'aux consommateurs (Q8).
- **−** Jusqu'à 500 ms de délai avant publication, sans effet sur l'ouverture d'une vente prévue des jours à l'avance.
- **−** Les doublons sont possibles : chaque consommateur doit être idempotent.
- **−** Une table de plus à surveiller : les lignes publiées s'accumulent (purge à prévoir, dette D15).
- **−** Le relais garde sa transaction ouverte pendant l'envoi à Redpanda : acceptable pour quelques événements par jour.
