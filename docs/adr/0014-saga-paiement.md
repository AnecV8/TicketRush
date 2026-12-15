# ADR 0014 — Saga de paiement orchestrée, blocage de 5 minutes et boîte d'envoi

Statut : Accepté

Date : 2026-12-14

Scénario(s) de qualité concerné(s) : Q1, Q3, Q6, Q7

## Contexte
Une vente se fait en trois temps : bloquer des places, débiter l'acheteur chez le prestataire de paiement, puis confirmer la vente et émettre les billets. Le prestataire est externe, simulé et volontairement instable (contrainte T5) : il peut refuser, répondre lentement, ou ne plus répondre du tout (Q3). Il ne participe à aucune transaction de notre base.

Trois risques en découlent :
- des places bloquées à vie par un acheteur qui ne paie jamais, ou par une instance arrêtée pendant le paiement (Q7) ;
- un acheteur débité deux fois, parce qu'il a recliqué ou que la requête a été rejouée ;
- une vente confirmée en base mais jamais annoncée à l'analytique (Q6) et à la file d'attente, si le service tombe entre l'écriture et la publication (la « double écriture » du cours).

## Décision
1. **Saga orchestrée par la réservation** ([`PayerReservation`](../../src/reservation/src/main/java/fr/esgi/ticketrush/reservation/application/PayerReservation.java)), avec une machine à états dans l'agrégat [`Reservation`](../../src/reservation/src/main/java/fr/esgi/ticketrush/reservation/domaine/Reservation.java) :
   `BLOQUEE → PAIEMENT_EN_COURS → CONFIRMEE`, ou `ANNULEE` (paiement refusé), ou `EXPIREE` (délai dépassé).
   - Transaction 1 : la réservation passe en `PAIEMENT_EN_COURS`.
   - Appel au prestataire, **hors transaction** : aucune connexion à la base n'est tenue pendant l'attente.
   - Transaction 2 : paiement accepté → places vendues, billets émis, `VenteConfirmee` dans la boîte d'envoi ; refusé → **compensation**, les places sont libérées ; pas de réponse → retour en `BLOQUEE`, l'acheteur peut réessayer.
2. **Blocage de 5 minutes**, plus court que le jeton d'admission (10 min) : l'acheteur admis a le temps de payer, et une place abandonnée revient vite en vente. Une tâche planifiée, toutes les 5 s, expire les réservations dépassées et libère leurs places. Une réservation restée en `PAIEMENT_EN_COURS` (instance arrêtée pendant l'appel) expire après 2 minutes de grâce.
3. **Verrou optimiste** (colonne `version`) sur la réservation : si le paiement et l'expiration arrivent au même moment, un seul des deux gagne. Une réservation payée n'est jamais expirée.
4. **Idempotence de bout en bout** : l'en-tête `Idempotency-Key` de l'acheteur rend la réservation rejouable (contrainte unique compte + clé) ; l'identifiant de la réservation sert de clé d'idempotence chez le prestataire ; un paiement rejoué sur une réservation confirmée renvoie le résultat sans débiter une deuxième fois ; la consommation de `VenteProgrammee` est idempotente (`ON CONFLICT DO NOTHING`).
5. **Résilience vers le prestataire** : délai de connexion de 500 ms, délai de réponse de 2 s, disjoncteur (ouvert après 5 échecs consécutifs, essai après 10 s). Pas de nouvelle tentative automatique : l'acheteur réessaie, et l'idempotence rend ce nouvel essai sans risque.
6. **Boîte d'envoi** (outbox), même modèle que le catalogue ([ADR 0009](0009-boite-envoi-catalogue.md)) : `VenteConfirmee` et `StockEpuise` sont écrits dans la même transaction que la vente, puis publiés sur `reservation.evenements` par un relais toutes les 500 ms.

## Alternatives écartées
- **Chorégraphie** (la réservation publie `PlacesBloquees`, un service de paiement réagit, etc.) : plus découplée, mais le processus n'est écrit nulle part, et il faudrait un service de paiement de plus. Ici, réservation et paiement sont un seul service ([ADR 0004](0004-decoupage-services.md)) : l'orchestration se lit d'un coup d'œil.
- **Appeler le prestataire dans la transaction** : simple, mais une connexion à la base reste prise pendant jusqu'à 2 s par paiement. Avec le prestataire en panne au pic, le pool de connexions s'épuise et la réservation entière tombe (Q2, Q3).
- **Nouvelles tentatives automatiques avec délai exponentiel** : utiles pour une erreur passagère, mais au pic, elles multiplient la charge sur un prestataire déjà en difficulté. Le disjoncteur et l'essai manuel de l'acheteur suffisent.
- **Pas d'expiration, libération seulement sur refus** : une instance arrêtée pendant le paiement bloquerait ses places pour toujours (Q7).

## Conséquences
- **+** Prestataire en panne (Q3) : réponse immédiate « paiement indisponible » grâce au disjoncteur, aucune place perdue ni vendue deux fois, places remises en vente à l'expiration ; la file et le catalogue ne sont pas touchés.
- **+** Aucune vente confirmée n'est perdue pour l'analytique (Q6) ni pour la file d'attente (`StockEpuise`) : l'événement attend dans la boîte d'envoi si Redpanda est en panne.
- **+** Instance arrêtée (Q7) : ses réservations en cours sont reprises par l'expiration des autres instances.
- **−** Une place abandonnée reste bloquée jusqu'à 5 minutes : au pic, des acheteurs voient « indisponible » une place qui reviendra.
- **−** Cas limite non traité : un paiement accepté par le prestataire mais jamais enregistré, parce que la réponse arrive après l'expiration ou parce que l'instance s'arrête entre le débit et la transaction 2. La réservation reste en PAIEMENT_EN_COURS (un nouvel essai reçoit 409), puis expire après 5 min + 2 min de grâce : le paiement n'est ni confirmé ni remboursé. Inscrit au registre de la dette (D18).
- **−** Le disjoncteur est un code maison de 50 lignes, sans métriques propres. Choisi pour être expliqué simplement ; une bibliothèque (Resilience4j) serait le remplacement naturel.
- **Point de sensibilité** : la durée du blocage. Plus longue, plus de places « fantômes » au pic ; plus courte, des acheteurs lents perdent leur place pendant le paiement.
