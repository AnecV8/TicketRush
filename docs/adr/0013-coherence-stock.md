# ADR 0013 — Le stock de places dans PostgreSQL, bloqué par une mise à jour conditionnelle

Statut : Proposé

Date : 2026-12-07

Scénario(s) de qualité concerné(s) : Q1, Q2, Q7

## Contexte
Q1 est la promesse principale de TicketRush : 50 000 acheteurs se disputent 5 000 places, et aucune ne doit être vendue deux fois. Au même instant, deux acheteurs peuvent demander la même place, sur deux instances différentes du service de réservation (Q7).

Le piège classique est le « lire puis écrire » : on lit que la place est libre, puis on l'écrit comme prise. Entre les deux, un autre acheteur a pu faire la même lecture, et les deux repartent avec la place. Un verrou en mémoire Java ne suffit pas non plus : il ne protège qu'une instance.

L'[ADR 0004](0004-decoupage-services.md) prévoyait les blocages de places dans Redis et les réservations dans PostgreSQL. Ce découpage fait deux sources de vérité pour une même place.

Au pic, la réservation ne reçoit que le débit admis par la file d'attente ([ADR 0010](0010-file-attente.md)), quelques dizaines d'acheteurs par seconde, pas les 50 000 d'un coup.

## Décision
Le stock vit **uniquement dans PostgreSQL**, dans le schéma `reservation` : une ligne par place, avec un statut `LIBRE`, `BLOQUEE` ou `VENDUE`. C'est la seule source de vérité. Cet ADR remplace la mention de Redis pour les blocages dans l'ADR 0004.

1. **Bloquer = une seule requête conditionnelle.** Les places demandées sont verrouillées dans l'ordre de leur identifiant (`SELECT … ORDER BY place_id FOR UPDATE`), puis seules celles encore `LIBRE` passent en `BLOQUEE` pour cette réservation. Un acheteur qui attend le verrou relit la ligne après l'autre : il la voit `BLOQUEE` et ne la prend pas. C'est la base qui arbitre, jamais le code Java.
2. **Tout ou rien.** Si une seule des places demandées manque, la transaction est annulée : rien n'est bloqué, l'acheteur reçoit un 409 et choisit d'autres places.
3. **Verrouiller dans l'ordre** évite les interblocages : deux acheteurs qui veulent les places A et B les prennent tous deux dans l'ordre A puis B.
4. **Deuxième barrière : le billet.** À la confirmation, un billet est émis par place dans la table `billet`, dont la clé primaire est la place. Même si une erreur de code laissait passer deux confirmations, la base refuserait le deuxième billet.
5. **Une contrainte de cohérence** dans le schéma : une place libre n'a pas de réservation, une place bloquée ou vendue en a une.

Requête : [`StockJdbc.BLOQUER`](../../src/reservation/src/main/java/fr/esgi/ticketrush/reservation/infrastructure/persistance/StockJdbc.java).

## Alternatives écartées
- **Compteur atomique dans Redis** (`DECR`, ou script Lua qui prend un ensemble de places) : très rapide, mais l'état de la place existe alors à deux endroits, Redis et PostgreSQL. Il faut les resynchroniser après une panne de Redis (risque R15 : sans persistance, les blocages seraient perdus), et une désynchronisation se paie en survente. Le gain de vitesse n'est pas nécessaire : la file d'attente limite déjà le débit.
- **Lire puis écrire, avec un verrou applicatif** (`synchronized`, ou verrou Redis) : le verrou Java ne protège qu'une instance (Q7) ; un verrou Redis ajoute un appel réseau et un point de panne, pour un résultat que la base donne déjà.
- **Niveau d'isolation SERIALIZABLE** : correct, mais les conflits deviennent des erreurs de sérialisation à réessayer côté code. La requête conditionnelle donne le même résultat en lecture validée (`READ COMMITTED`), sans nouvelle tentative.
- **Verrou optimiste sur chaque place** (colonne version) : correct aussi, mais il faut lire puis écrire chaque place, et gérer les échecs un par un, pour 1 à 4 places par réservation.

## Conséquences
- **+** Zéro survente prouvé sur un vrai PostgreSQL 16 : 50 000 acheteurs concurrents sur 5 000 places, 120 connexions en parallèle, 0 place vendue deux fois, 0 interblocage ([`load-tests/preuve-sql-survente.py`](../../load-tests/preuve-sql-survente.py), 14/12/2026).
- **+** Plusieurs instances de réservation peuvent tourner sans se coordonner (Q7) : elles partagent la même base.
- **+** Une seule technologie à comprendre pour la cohérence ; aucune resynchronisation à écrire.
- **−** Toute la charge de réservation tombe sur l'unique instance PostgreSQL, partagée avec le catalogue et l'analytique (risques R4 et R11). Acceptable parce que la file d'attente borne le débit.
- **−** Deux acheteurs qui veulent la même place attendent l'un l'autre quelques millisecondes (verrou de ligne). Sans effet mesurable au débit d'admission.
- **Point de sensibilité** : le débit d'admission de la file (ADR 0010). S'il est trop haut, les verrous de ligne s'accumulent et Q2 (p95 < 1 s) se dégrade avant Q1, qui reste garanti.
