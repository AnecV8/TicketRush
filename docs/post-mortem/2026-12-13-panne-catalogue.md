# Post-mortem — Catalogue arrêté : la passerelle bloque toute l'API

| Champ     | Valeur                                                                                                       |
|-----------|--------------------------------------------------------------------------------------------------------------|
| Date      | 13/12/2026, pendant la mesure du scénario Q8 (panne injectée volontairement, sur un seul poste)              |
| Gravité   | Majeure : la file d'attente, service en bon état, ne répond plus ; le budget d'erreur d'une heure est épuisé |
| Durée     | Panne du catalogue de 72 s, erreurs jusqu'à 24 s après son redémarrage                                       |
| Rédaction | Mariam (plateforme)                                                                                          |
| Statut    | Corrigé par la [PR #46](https://github.com/AnecV8/TicketRush/pull/46), vérifié en rejouant la panne          |

Ce post-mortem est **sans reproche** : il cherche ce qui, dans le système et dans notre façon de travailler, a laissé la panne se propager, et non qui s'est trompé.

## Résumé

Pour mesurer Q8, on arrête brutalement le catalogue (`docker kill`) pendant qu'un trafic régulier passe par la passerelle. Le catalogue en panne devait faire échouer les seules lectures du catalogue. En réalité, la passerelle attend la connexion au catalogue sans délai maximal : ses 200 fils de traitement (*threads*) s'épuisent, et **toute l'API cesse de répondre**, y compris la file d'attente, qui n'a pourtant aucun lien avec le catalogue.

L'alerte « Service muet » nomme le catalogue en moins d'une minute : Q8 est atteint. Mais l'alerte sur les erreurs 5xx arrive tard, et le SLO de latence, mesuré à la passerelle, ne voit pas le blocage. Un délai de connexion de 2 s ([PR #46](https://github.com/AnecV8/TicketRush/pull/46)) supprime la propagation : rejouée avec la correction, la même panne ne touche plus que le catalogue.

## Impact

Chiffres du rejeu sans la correction (essai A, voir [Méthode](#méthode)) : 9 030 requêtes en 8,2 min, soit 18,3 requêtes par seconde, pour moitié des lectures du catalogue et pour moitié des consultations de la position dans la file d'attente.

| Qui                    | Effet                                                                                                                                                                 |
|------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Visiteurs du catalogue | 870 erreurs 502 : presque toutes les lectures, de la panne jusqu'à 24 s après le redémarrage. Les premières ont attendu jusqu'à 39 s avant leur 502, une jusqu'à 70 s |
| Acheteurs dans la file | Service en bon état, mais 122 requêtes servies en plus de 1 s, jusqu'à 13,7 s : pendant 13,7 s, la passerelle n'a répondu à personne                                  |

Effet sur les SLO de la [section 8](../arc42/08-concepts-transverses.md#slo-et-budgets-derreur), sur l'essai :

| SLO                            | Objectif sur 1 h | Mesuré à la passerelle | Mesuré par le client | Budget d'erreur                                                                   |
|--------------------------------|------------------|------------------------|----------------------|-----------------------------------------------------------------------------------|
| Disponibilité de la passerelle | 99 %             | 90,3 %                 | 90,4 %               | 870 erreurs pour un budget d'une heure de 659 requêtes à ce débit : 132 %, épuisé |
| Latence de la passerelle       | 95 %             | 97,0 %                 | 94,3 %               | Tenu d'après la passerelle, manqué d'après le client                              |

- **Une panne de 72 s consomme plus que le budget d'une heure entière.** L'alerte « Budget d'erreur de la passerelle consommé trop vite » s'est déclenchée, avec un taux de consommation de 48 sur 1 min. La règle de la section 8 s'applique : post-mortem, et la cause passe en tête du travail suivant.
- La première mesure de Q8 ([section 10](../arc42/10-qualite.md#q8--diagnostic-dune-panne)), le même jour, avait donné un blocage plus long : environ 50 s d'attente avant chaque 502, et 20 à 27 s sans aucune réponse.

## Chronologie

T0 : le catalogue est tué. Il est redémarré à T0 + 72 s. Les heures viennent de l'essai A ; la dernière colonne rappelle la première mesure de Q8 quand elle l'a relevée.

| Moment     | Ce qui se passe                                                                                                                                                      | Première mesure de Q8    |
|------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------|
| T0         | `docker kill` du catalogue. Les lectures en cours restent sans réponse                                                                                               |                          |
| T0 + 1 s   | Premières 502 renvoyées en 0,1 s ; mais la plupart des appels au catalogue restent en attente de connexion                                                           |                          |
| T0 + 13 s  | Première mesure seulement (non relevé dans l'essai A) : Tempo montre une trace de la passerelle en erreur, `java.net.ConnectException` vers `catalogue`, réponse 502 | 13 s                     |
| T0 + 23 s  | Les 200 fils de la passerelle attendent tous le catalogue : plus aucune réponse, pour aucune route                                                                   |                          |
| T0 + 37 s  | Les premiers appels au catalogue reçoivent enfin leur 502, des fils se libèrent : la passerelle répond de nouveau                                                    | 20 à 27 s de silence     |
| T0 + 39 s  | Alerte **« Service muet depuis plus de 30 s »** sur `catalogue` : le service en cause est nommé                                                                      | 25 s                     |
| T0 + 55 s  | Alerte 5xx en attente (*Pending*) sur `catalogue` : 85 % de 5xx                                                                                                      |                          |
| T0 + 63 s  | Alerte « Budget d'erreur de la passerelle consommé trop vite »                                                                                                       |                          |
| T0 + 72 s  | Redémarrage du catalogue                                                                                                                                             |                          |
| T0 + 75 s  | Alerte **« Erreurs serveur au-dessus du SLO »** déclenchée sur `catalogue`                                                                                           | 55 s (77 s au 1er essai) |
| T0 + 96 s  | Dernière 502 : le catalogue a mis 24 s à démarrer                                                                                                                    |                          |
| T0 + 99 s  | « Service muet » s'éteint (27 s après le redémarrage)                                                                                                                | 24 s après               |
| T0 + 165 s | L'alerte 5xx s'éteint (1 min 34 s après le redémarrage) : retour à la normale                                                                                        | 1 min 30 s après         |

## Cause racine

L'enchaînement, du symptôme à la cause :

1. **Toute l'API ne répond plus** parce que les 200 fils de la passerelle sont occupés. La passerelle utilise le pool de fils de Tomcat, sans threads virtuels ([ADR 0008](../adr/0008-technologie-passerelle.md)) : quand il est plein, les requêtes suivantes attendent, quelle que soit leur route.
2. **Les fils sont occupés** parce que chaque appel au catalogue arrêté attend l'établissement de la connexion. Le conteneur ne répond plus du tout, et rien dans la passerelle ne coupe cette attente : elle a duré environ 37 s dans le rejeu, 50 s dans la première mesure. À 9 lectures du catalogue par seconde, les 200 fils sont pris en un peu plus de 20 s.
3. **Rien ne coupe l'attente** parce que les routes de la passerelle n'ont aucun délai de connexion. L'ADR 0008 a dimensionné la passerelle pour le pic (Q4), quand les services répondent ; le cas d'un service qui ne répond plus n'y était pas traité.
4. **Le défaut n'avait pas été vu** parce que les tests de la passerelle remplacent les services par un faux serveur HTTP (`ScenarioQ5Test`), et que Q8 mesurait jusqu'ici la détection d'une panne, pas son confinement.

Facteurs aggravants, du côté de la détection :

- L'alerte sur les 5xx dépend des 502 : tant que la passerelle attend, il n'y en a pas. Elle arrive donc après l'alerte « Service muet », qui ne dépend pas de la passerelle.
- Le SLO de latence est mesuré à la passerelle, qui ne compte une requête qu'à partir du moment où un fil la prend. L'attente d'un fil libre n'est comptée nulle part : la passerelle annonce 97,0 % de requêtes en moins de 1 s, le client en voit 94,3 %.
- Sur le tableau de bord, le panneau « Erreurs serveur (5xx), par service » range ces 502 sous `passerelle`, pas sous `catalogue`. Seule l'alerte, qui lit la route, nomme le catalogue.
- Le panneau des journaux est inutilisable : les avertissements de l'analytique, qui attend le topic `reservation.evenements`, recouvrent ceux de la passerelle.

## Ce qui a bien marché

- **Q8 est atteint** : l'alerte « Service muet » nomme le catalogue en 25 à 41 s selon l'essai, moins d'une minute après la panne. Elle avait été ajoutée pour Q8, justement parce que l'alerte 5xx était trop lente au premier essai.
- La trace de Tempo montre la cause dès 13 s : `ConnectException` vers `catalogue`.
- L'alerte de consommation du budget a vu que la panne épuisait le budget de l'heure.
- Le catalogue redémarré, tout est revenu sans intervention, et les alertes se sont éteintes seules.
- La panne a été injectée pendant une mesure, pas pendant la soutenance.
- La correction est petite, et son test échoue sans elle : `ServiceInjoignableTest` attend une 502 en moins de 5 s.

## Ce qui a mal marché

- **La panne d'un service a rendu toute l'API injoignable.** Le découpage en services ([ADR 0004](../adr/0004-decoupage-services.md)) doit au contraire limiter une panne à son service ; ici, c'est la passerelle qui l'a propagée.
- L'alerte 5xx est arrivée entre 55 et 77 s selon l'essai : tout près de la minute de Q8, ou au-delà.
- Le SLO de latence a été déclaré tenu alors que les clients attendaient.
- Le tableau de bord rangeait les erreurs sous la passerelle, et ses journaux n'aidaient pas.
- Les durées varient d'un essai à l'autre (attente de 37 à 50 s, silence de 14 à 27 s) : une seule mesure ne suffit pas pour fixer un chiffre.

## Vérification de la correction

La même panne rejouée sur `main` avec la correction de la [PR #46](https://github.com/AnecV8/TicketRush/pull/46) (essai B), comparée à l'essai A :

| Mesure                                                           | A : sans correction         | B : délai de connexion de 2 s |
|------------------------------------------------------------------|-----------------------------|-------------------------------|
| Attente d'une lecture du catalogue avant sa 502                  | jusqu'à 39 s (70 s au plus) | 2,0 s (7,2 s au plus)         |
| Plus longue période sans aucune réponse de la passerelle         | 13,7 s                      | 0,9 s                         |
| Requêtes de la file d'attente servies en plus de 1 s             | 122, jusqu'à 13,7 s         | 0 (0,1 s au plus)             |
| Alerte « Service muet » sur `catalogue`                          | 39 s                        | 41 s                          |
| Alerte 5xx : en attente, puis déclenchée                         | 55 s, puis 75 s             | 27 s, puis 47 s               |
| Erreurs 502                                                      | 870                         | 872                           |
| Latence : part des requêtes en moins de 1 s (passerelle, client) | 97,0 %, 94,3 %              | 95,6 %, 95,6 %                |

- **La panne reste confinée au catalogue** : la file d'attente ne la voit plus.
- L'alerte 5xx arrive 28 s plus tôt, puisque les 502 ne se font plus attendre. « Service muet » reste la plus rapide.
- La correction ne réduit pas le nombre d'erreurs : le catalogue reste arrêté, et ses lectures échouent toujours. Elle n'épargne donc pas le budget d'erreur ; il faudrait pour cela plusieurs instances du catalogue.
- La passerelle et le client mesurent de nouveau la même latence.
- La mesure de Q8, refaite le 14/12 sur `main` après la fusion de la correction, donne les mêmes résultats à 2 s près ([section 10](../arc42/10-qualite.md#q8--diagnostic-dune-panne)).

## Actions

État au 14/12/2026.

| #  | Action                                                                                                                                                                              | Type       | Responsable | Lien                                                                                 | État            |
|----|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------|-------------|--------------------------------------------------------------------------------------|-----------------|
| A1 | Délai de connexion de 2 s de la passerelle vers les services, et test `ServiceInjoignableTest`                                                                                      | Correction | Basma       | [PR #46](https://github.com/AnecV8/TicketRush/pull/46), ADR 0008                     | Fait (#46)      |
| A2 | Noter dans la section 8 que le SLO de latence, mesuré à la passerelle, ne compte pas l'attente d'un fil libre                                                                       | Détection  | Mariam      | [Section 8](../arc42/08-concepts-transverses.md#slo-et-budgets-derreur)              | Fait (cette PR) |
| A3 | Ajouter « reste bloquée par un service arrêté » au risque R6, et le résultat de Q8 au risque R7                                                                                     | Suivi      | Mariam      | [Section 11](../arc42/11-risques-dette.md)                                           | Fait (cette PR) |
| A4 | Après la fusion de A1 : mettre à jour le résultat de Q8 et la phrase « environ 50 s » de la section 8                                                                               | Suivi      | Mariam      | [Q8](../arc42/10-qualite.md#q8--diagnostic-dune-panne)                               | Fait (cette PR) |
| A5 | Ranger les 502 de la passerelle sous le service appelé, sur le panneau « Erreurs serveur (5xx), par service », comme le fait l'alerte                                               | Détection  | Mariam      | [Tableau de bord](../../observabilite/grafana/tableaux-de-bord/vente-en-direct.json) | Fait (#49)      |
| A6 | Filtrer du panneau des journaux l'avertissement répété à chaque tentative quand le topic `reservation.evenements` n'existe pas encore                                               | Détection  | Mariam      | [Tableau de bord](../../observabilite/grafana/tableaux-de-bord/vente-en-direct.json) | Fait (#50)      |
| A7 | Un service qui accepte la connexion puis ne répond pas bloque encore la passerelle (pas de délai de lecture, à cause du flux SSE) : disjoncteur (*circuit breaker*) s'il se produit | Prévention | Basma       | ADR 0008 ([PR #46](https://github.com/AnecV8/TicketRush/pull/46)), risque R6         | À surveiller    |

## Méthode

- Copie de `main` au commit `3eccffc` (essai A), puis la même copie avec les fichiers de la PR #46 (essai B), lancées l'une après l'autre sur un seul poste, sous un autre nom de projet Compose, services limités à 512 Mo comme dans `docker-compose.yml`. Chaque copie a été supprimée après l'essai (`docker compose down -v`).
- Trafic : un script Node envoie toutes les 100 ms une lecture du catalogue (`GET /api/catalogue/spectacles`, publique) et une consultation de position (`GET /api/file-attente/ventes/{id}/position`, avec le jeton d'`acheteur1`). Il note pour chaque requête son départ, sa fin et son code. La consultation de position répond 404 « Aucune vente programmée » : c'est une réponse de la file d'attente, comptée comme réussie par le SLO de disponibilité.
- Déroulé : 3 min de régime normal, `docker kill` du catalogue, `docker compose start catalogue` 72 s plus tard, puis 4 min d'observation.
- Alertes : état relevé toutes les 2 s par l'API de Grafana ; les heures des alertes sont donc précises à 2 s près, et Grafana évalue les règles toutes les 10 s.
- SLO : requêtes de la section 8, sur l'heure écoulée, lues à la fin de l'essai. La part mesurée « par le client » est calculée sur les requêtes du script.
- La première mesure de Q8 est celle de la [section 10](../arc42/10-qualite.md#q8--diagnostic-dune-panne).
