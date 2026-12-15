# 10. Exigences de qualité

## Arbre d'utilité

```mermaid
flowchart LR
  U[Utilité]
  U --> I[Intégrité]
  U --> P[Performance]
  U --> D[Disponibilité]
  U --> S[Sécurité]
  U --> E[Équité]
  U --> O[Observabilité]
  U --> M[Modifiabilité]
  U --> DP[Déployabilité]

  I --> I1[Cohérence des ventes] --> Q1["Q1 · Zéro survente (H,H)"]

  P --> P1[Latence de réservation] --> Q2["Q2 · p95 < 1 s (H,H)"]
  P --> P2[Absorption du pic] --> Q4["Q4 · File d'attente (H,M)"]
  P --> P3[Fraîcheur de l'analytique] --> Q6["Q6 · Vente visible < 5 s (H,H)"]
  P --> P4[Consultation du catalogue] --> Q14["Q14 · Catalogue p95 < 300 ms (M,M)"]

  D --> D1[Panne d'un prestataire] --> Q3["Q3 · Paiement en panne (H,H)"]
  D --> D2[Panne d'une instance] --> Q7["Q7 · Reprise < 30 s (H,H)"]
  D --> D3[Reprise après panne] --> Q9["Q9 · Rattrapage analytique (M,M)"]

  S --> S1[Contrôle d'accès] --> Q5["Q5 · Requête sans jeton (H,M)"]
  S --> S2[Abus et robots] --> Q13["Q13 · Doublons et jetons rejoués (H,M)"]
  E --> E1[Ordre d'admission] --> Q12["Q12 · Admis dans l'ordre d'arrivée (H,M)"]
  O --> O1[Diagnostic] --> Q8["Q8 · Cause < 1 min (H,M)"]
  M --> M1[Ajout d'un consommateur] --> Q10["Q10 · Producteurs inchangés (M,M)"]
  DP --> DP1[Lancement local] --> Q11["Q11 · Une commande (M,B)"]
```

## Scénarios de qualité

Priorité notée (Importance pour le métier, Difficulté technique), chacune Haute, Moyenne ou Basse. Les scénarios (H,H) guident l'architecture.

| #   | Attribut      | Scénario                                                                                                                        | Mesure                                                                                                                           | Priorité | Vérification                                                      |
|-----|---------------|---------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------|----------|-------------------------------------------------------------------|
| Q1  | Intégrité     | 50 000 acheteurs tentent de réserver les 5 000 places au même moment                                                            | 0 place vendue deux fois, billets vendus ≤ 5 000                                                                                 | (H,H)    | Test de charge k6 et contrôle en base                             |
| Q2  | Performance   | Pendant le pic, un acheteur admis réserve une place                                                                             | p95 < 1 s, moins de 1 % d'erreurs serveur                                                                                        | (H,H)    | Seuils k6                                                         |
| Q3  | Disponibilité | Le prestataire de paiement échoue ou ne répond plus pendant la vente                                                            | 0 place perdue ni vendue deux fois, places libérées à l'expiration de la réservation temporaire, le reste du parcours fonctionne | (H,H)    | Injection de panne sur le prestataire simulé                      |
| Q4  | Performance   | 50 000 acheteurs arrivent dans la file d'attente en une minute                                                                  | Position et temps d'attente affichés en moins de 2 s (p95), moins de 1 % d'erreurs serveur, aucun service ne redémarre           | (H,M)    | Test de charge k6                                                 |
| Q5  | Sécurité      | Une requête de réservation arrive sans jeton valide                                                                             | 100 % refusées par la passerelle (401) avant d'atteindre le service                                                              | (H,M)    | Test automatisé en CI                                             |
| Q6  | Performance   | Une vente est confirmée pendant le pic                                                                                          | Visible sur le tableau de bord de l'organisateur en moins de 5 s (p95)                                                           | (H,H)    | Métrique de délai de bout en bout dans Grafana                    |
| Q7  | Disponibilité | Une instance du service de réservation s'arrête pendant la vente                                                                | La vente reprend en moins de 30 s, aucune réservation confirmée perdue                                                           | (H,H)    | Injection de panne (arrêt du conteneur)                           |
| Q8  | Observabilité | Une panne est injectée pendant la démonstration                                                                                 | Le service en cause est identifié en moins d'une minute                                                                          | (H,M)    | Tableau de bord et traces, en soutenance                          |
| Q9  | Disponibilité | Le service d'analytique redémarre après une panne                                                                               | Il rattrape son retard depuis Redpanda, compteurs identiques à ceux de la réservation                                            | (M,M)    | Comparaison après redémarrage                                     |
| Q10 | Modifiabilité | Un nouveau consommateur d'événements est ajouté (par exemple des notifications)                                                 | Aucune modification des services producteurs                                                                                     | (M,M)    | Fonctions de fitness : dépendances et contrats                    |
| Q11 | Déployabilité | Un membre lance le projet sur un poste neuf                                                                                     | Tous les services prêts en moins de 5 min avec une seule commande, hors téléchargement des images                                | (M,B)    | Job « Infrastructure » de la CI                                   |
| Q12 | Équité        | Deux acheteurs entrent dans la file d'attente à 100 ms d'écart pendant le pic                                                   | Admis dans l'ordre d'arrivée : 0 inversion sur tout le test ; 0 réservation sans jeton d'admission valide                        | (H,M)    | Test de charge k6 : ordre d'admission comparé à l'ordre d'arrivée |
| Q13 | Sécurité      | Un robot ouvre 1 000 sessions avec le même compte, ou rejoue un jeton d'admission expiré, falsifié ou émis pour un autre compte | Une seule position par compte et par vente ; 100 % des jetons invalides refusés                                                  | (H,M)    | Tests automatisés en CI et script k6 « robot »                    |
| Q14 | Performance   | Pendant le pic, 50 000 acheteurs consultent la fiche de l'événement et le plan de salle                                         | p95 < 300 ms, moins de 1 % d'erreurs ; une modification de l'organisateur visible en moins de 5 s                                | (M,M)    | Seuils k6 ; job CI « Performance » (fitness)                      |

## Détail des scénarios moteurs

Les résultats mesurés, la méthode et les défauts trouvés sont rassemblés dans le [rapport des tests de charge et de résilience](../rapports/charge-et-resilience.md).

### Q1 — Zéro survente
- **Source** : 50 000 acheteurs virtuels (k6)
- **Stimulus** : demandes de réservation simultanées sur les mêmes places
- **Artefact** : service de réservation et sa base de données
- **Environnement** : ouverture de la vente, charge maximale
- **Réponse** : chaque place est attribuée au plus une fois ; les demandes perdantes reçoivent un refus explicite
- **Mesure** : 0 place attribuée deux fois, billets vendus ≤ 5 000
- **Résultat mesuré** (15/12/2026, test k6 de bout en bout, poste de Mariam) : ✅ 50 000 acheteurs à 50 par seconde sur une vente de 5 000 places : 4 990 places vendues, 4 990 billets, 0 place vendue deux fois ([`q1-zero-survente.js`](../../load-tests/q1-zero-survente.js), contrôle par [`verifier-q1.sql`](../../load-tests/verifier-q1.sql), [rapport](../rapports/charge-et-resilience.md#q1-et-q2--zéro-survente-et-latence-de-réservation)). La concurrence directe sur les mêmes places est couverte par la preuve SQL du 14/12 : 50 000 acheteurs concurrents, 120 connexions, 0 place vendue deux fois, 0 interblocage ([`preuve-sql-survente.py`](../../load-tests/preuve-sql-survente.py), [ADR 0013](../adr/0013-coherence-stock.md)).

### Q2 — Latence de réservation
- **Source** : acheteurs admis par la file d'attente
- **Stimulus** : demande de réservation d'une place
- **Artefact** : passerelle et service de réservation
- **Environnement** : pic de la mise en vente
- **Réponse** : la place est réservée temporairement ou refusée
- **Mesure** : p95 < 1 s, moins de 1 % d'erreurs serveur
- **Résultat mesuré** (15/12/2026, même test) : ✅ p95 de 21,6 ms (p99 de 450 ms), 0 erreur serveur, 0 acheteur non servi, à 50 demandes par seconde, le débit d'admission de la file ([ADR 0010](../adr/0010-file-attente.md)). Au-delà, la pile sature (p95 de 29,96 s à 200 par seconde, la passerelle s'arrête), mais le zéro survente tient. À 50 par seconde, la réservation utilise environ 500 Mo sur 512 : N ne peut pas monter sans plus de mémoire ou d'instances (R3, action V7) ([rapport](../rapports/charge-et-resilience.md#q1-et-q2--zéro-survente-et-latence-de-réservation)).

### Q3 — Panne du prestataire de paiement
- **Source** : prestataire de paiement simulé
- **Stimulus** : erreurs ou absence de réponse pendant la vente
- **Artefact** : saga de réservation et de paiement
- **Environnement** : vente en cours, charge normale à forte
- **Réponse** : les paiements en échec déclenchent la compensation ; les places réservées sont libérées à l'expiration ; la file et le catalogue continuent de fonctionner
- **Mesure** : 0 place perdue, 0 place vendue deux fois
- **Résultat mesuré** (15/12/2026, test k6 de 30 000 acheteurs, action V8) : ✅ `paiement-simule` arrêté 62 s en pleine vente. 1 189 paiements reçoivent 503 sans attendre (le disjoncteur limite les appels en échec à 23), et la réservation continue (p95 de 21,1 ms). 5 min plus tard, les 1 189 réservations non payées expirent et leurs 1 541 places reviennent en vente, dont 1 235 revendues. À la fin : 4 635 places vendues pour 4 635 billets, 0 vendue deux fois, 0 restée bloquée ([rapport](../rapports/charge-et-resilience.md#q3--prestataire-de-paiement-arrêté-pendant-la-vente)). L'alerte « Prestataire de paiement muet » part en 37 s ([runbook](../runbook.md)). Les cas limites sont couverts par les tests de la saga ([`PayerReservationTest`](../../src/reservation/src/test/java/fr/esgi/ticketrush/reservation/application/PayerReservationTest.java)) : aucun double débit.

### Q6 — Fraîcheur de l'analytique
- **Source** : service de réservation
- **Stimulus** : confirmation d'une vente
- **Artefact** : flux d'événements et service d'analytique
- **Environnement** : pic de la mise en vente
- **Réponse** : la vente est comptée et affichée sur le tableau de bord de l'organisateur
- **Mesure** : délai entre la confirmation et l'affichage < 5 s (p95)
- **Résultat mesuré de bout en bout** (15/12/2026) : ✅ **p95 de 1,5 s** entre la vente et le flux SSE du tableau de bord, sur deux ventes à 50 demandes par seconde, sans aucune vente perdue. Avant correction, le relais de la réservation publiait par lots de 20, moins vite que les ventes au pic : p95 de 6,7 à 16,3 s ❌. Il publie maintenant par lots de 200. Détail : [rapport](../rapports/charge-et-resilience.md#q6--fraîcheur-de-lanalytique).
- **Première mesure, analytique seule** (13/12/2026, un seul poste, services limités à 512 Mo) : p95 de 0,85 s (p99 de 0,97 s) sur une rafale de 12 000 ventes en une minute, environ 200 par seconde : toutes comptées en moins de 1 s, et le panneau de Grafana n'a pas dépassé 0,96 s. La réservation n'existait pas encore : les `VenteConfirmee` ont été publiées à la main dans `reservation.evenements` avec `rpk topic produce`, au format du [contrat](../../contrats/reservation/VenteConfirmee.v1.schema.json), le champ `time` fixé juste avant l'envoi. La mesure couvre donc Redpanda et l'analytique (seuil de 4 s de l'[ADR 0007](../adr/0007-traitement-flux-analytique.md), §5), sans le relais de l'outbox ni l'envoi SSE. Au premier essai, les seaux par défaut de l'histogramme (0, 5, 10 s…) faisaient lire 4,75 s quel que soit le délai : ils sont maintenant resserrés autour de 4 s. Méthode : histogramme `ticketrush.analytique.vente.delai`, panneau « Délai entre une vente et son affichage, p95 » du tableau de bord « TicketRush — vente en direct ».

### Q9 — Rattrapage de l'analytique
- **Source** : panne de la base de données ou du service d'analytique
- **Stimulus** : PostgreSQL, puis l'analytique, s'arrêtent pendant que les ventes continuent d'arriver
- **Artefact** : service d'analytique et son groupe de consommateurs `analytique`
- **Environnement** : vente en cours
- **Réponse** : au redémarrage, l'analytique reprend au dernier offset validé, relit ce qui lui manque et écarte les événements déjà comptés ([ADR 0007](../adr/0007-traitement-flux-analytique.md), §1 et §3)
- **Mesure** : retard du groupe revenu à 0 ; compteurs identiques aux ventes confirmées ; aucun doublon compté
- **Résultat mesuré** (13/12/2026, un seul poste) : ✅ pendant 2 min 30 s, 10 000 nouvelles ventes et 2 000 doublons (ventes déjà comptées, republiées avec le même `id`), publiés à la main comme pour Q6. PostgreSQL arrêté 26 s : les lots sont réessayés toutes les 2 s et le p95 de Q6 monte à 43 s. Puis l'analytique tuée (`docker kill`) 31 s : au redémarrage, `rpk group describe analytique` montre un retard de 2 400 messages, revenu à **0** moins d'une minute après. Les agrégats sont **exacts** : 22 320 ventes uniques publiées depuis le début, soit 22 319 places en fosse et 22 268 assises, pour 1 004 355,00 € et 1 447 420,00 €, identiques à `ventes_par_categorie` ; 24 320 messages lus. Les 2 000 doublons sont écartés ; le compteur `deja_traite` en montre 1 950, car l'instance tuée n'a pas pu envoyer ses 50 derniers. La métrique de retard du client Kafka est restée à 0 pendant les deux pannes : le retard se lit avec `rpk`, le rattrapage dans le panneau « Ventes comptées par l'analytique, par seconde ».

### Q7 — Panne d'une instance
- **Source** : comité, pendant la soutenance
- **Stimulus** : arrêt brutal d'une instance du service de réservation
- **Artefact** : service de réservation
- **Environnement** : vente en cours
- **Réponse** : le trafic bascule sur les instances restantes ; les réservations en cours sont reprises ou expirent proprement
- **Mesure** : la vente reprend en moins de 30 s, aucune réservation confirmée perdue
- **Résultat mesuré** : le 15/12/2026, avec deux instances et 50 demandes par seconde, la vente reprend **3 s** après l'arrêt brutal de l'une d'elles (3,5 à 4,2 s au pire moment), aucune réservation confirmée perdue ✅. Avant correction, la passerelle gardait 30 s l'adresse de l'instance arrêtée : jusqu'à 29 s. Les paiements coupés expirent et leurs places sont remises en vente ([ADR 0014](../adr/0014-saga-paiement.md)). Détail : [rapport](../rapports/charge-et-resilience.md#q7--une-instance-de-réservation-arrêtée-pendant-la-vente).

### Q8 — Diagnostic d'une panne
- **Source** : comité, pendant la soutenance
- **Stimulus** : arrêt brutal d'un service pendant que des acheteurs utilisent l'API
- **Artefact** : services, passerelle et conteneur d'observabilité
- **Environnement** : vente en cours, trafic normal
- **Réponse** : une alerte nomme le service en cause ; le tableau de bord « TicketRush — vente en direct » et les traces de Tempo le confirment
- **Mesure** : service en cause identifié moins d'une minute après la panne
- **Résultat mesuré** (14/12/2026, `main` avec la correction de la [PR #46](https://github.com/AnecV8/TicketRush/pull/46), un seul poste, services limités à 512 Mo) : ✅ 18 requêtes par seconde envoyées à la passerelle (catalogue et file d'attente), puis le catalogue arrêté par `docker kill` pendant 72 s. L'alerte sur les 5xx nomme le **catalogue** dès **29 s** (en attente), puis se déclenche à **49 s** ; l'alerte « Service muet depuis plus de 30 s » le nomme à **43 s**. Les lectures du catalogue reçoivent leur 502 en 2 s (7,2 s au plus), et la file d'attente n'est pas touchée (0,1 s au plus). Sur le tableau de bord, ces 502 apparaissent sous « catalogue, via la passerelle », et le panneau des journaux ne montre que les avertissements de la passerelle « Service en aval injoignable » vers `catalogue`. Tempo montre dès **2 s** une trace de la passerelle en erreur : son appel à `catalogue` échoue (`HttpConnectTimeoutException`) et elle répond 502. Au redémarrage du catalogue, l'alerte « Service muet » s'éteint en 31 s, celle des 5xx en 1 min 28 s. Première mesure (13/12/2026, avant la correction) : la passerelle attendait environ 50 s avant chaque 502 et n'a plus rien répondu pendant 20 à 27 s, même pour la file d'attente ; l'alerte sur les 5xx n'arrivait qu'à 55 s ([post-mortem](../post-mortem/2026-12-13-panne-catalogue.md)). Méthode : [alertes de la section 8](08-concepts-transverses.md#alertes), état relevé toutes les 2 s par l'API de Grafana.

### Q4 — Absorption du pic par la file d'attente
- **Source** : 50 000 acheteurs virtuels (k6), dont une partie recharge sa page
- **Stimulus** : demandes d'entrée dans la file d'attente, toutes dans la minute qui suit l'ouverture
- **Artefact** : passerelle et service File d'attente
- **Environnement** : ouverture de la vente, charge maximale
- **Réponse** : chaque acheteur reçoit une position et un temps d'attente estimé ; la réservation ne reçoit que le débit d'admission fixé, pas le pic
- **Mesure** : position et temps d'attente affichés en moins de 2 s (p95), moins de 1 % d'erreurs serveur, aucun service ne redémarre
- **Remarque** : une vraie mise en vente attire plusieurs centaines de milliers de personnes. 50 000 est ce qu'un seul poste peut simuler (contrainte T2) ; la file étant sans état dans le service (état dans Redis), on monte en charge en ajoutant des instances.
- **Résultat mesuré** (12/12/2026, un seul poste partagé, services limités à 512 Mo) : ❌ non atteint. Le poste tient **8 000 arrivées par minute** (p95 de 117 ms, 0 % d'erreur). À 50 000 par minute, la passerelle sature : p95 de 15,4 s, seuls 13 540 acheteurs ont été servis dans la minute : k6 a abandonné les 36 461 autres arrivées (73 %), faute d'acheteurs virtuels libres. Les requêtes envoyées n'ont donné aucune erreur et aucun service n'a redémarré. La file d'attente seule n'est pas le goulot. Détail et méthode : [`load-tests/`](../../load-tests/README.md), [ADR 0008](../adr/0008-technologie-passerelle.md).
- **Seconde mesure** (14/12/2026, par Mariam, sur un poste plus puissant : 8 processeurs, 8 Go ; services toujours limités à 512 Mo et déjà démarrés) : ❌ toujours non atteint, mais nettement mieux. À 8 000 arrivées par minute (chauffe), p95 de 151 ms et 0 % d'erreur (117 ms sur le premier poste). **40 013 arrivées servies sur 50 000** dans la minute (80 %, contre 27 % sur le premier poste), p95 de 3,91 s pour 2 s visées, 0 % d'erreur ; k6 a abandonné les 9 989 autres arrivées. En fin de test, la file d'attente utilisait 499 Mo sur 512 et la passerelle 486 Mo sur 512. Lecture : avec le même code, le résultat suit la puissance du poste, donc la première mesure mesurait surtout le poste (R1). La mémoire est presque au plafond de 512 Mo (contrainte T2 ; la JVM peut en prendre 75 % pour ses objets, `MaxRAMPercentage=75`) : au-delà, Docker arrêterait le service (Exited 137), sans le relancer. C'est la prochaine piste, à vérifier par une mesure.

### Q5 — Requête sans jeton valide
- **Source** : client HTTP sans jeton, avec un jeton expiré ou signé par une autre clé
- **Stimulus** : requête de réservation
- **Artefact** : passerelle d'API
- **Environnement** : fonctionnement normal et pic
- **Réponse** : la passerelle refuse la requête (401) sans la transmettre au service ; le refus est compté dans une métrique
- **Mesure** : 100 % des requêtes refusées, 0 requête reçue par le service Réservation

### Q12 — Équité de l'admission
- **Source** : deux acheteurs, ou le script k6 qui enregistre l'heure d'arrivée de chaque acheteur virtuel
- **Stimulus** : entrées dans la file d'attente à 100 ms d'écart, après l'ouverture de la vente
- **Artefact** : service File d'attente
- **Environnement** : pic de la mise en vente
- **Réponse** : les acheteurs sont admis dans l'ordre d'arrivée ; la réservation refuse toute demande sans jeton d'admission valide
- **Mesure** : 0 inversion entre l'ordre d'arrivée et l'ordre d'admission sur tout le test ; 0 réservation sans jeton d'admission valide
- **Remarque** : les acheteurs arrivés avant l'ouverture sont tirés au sort ([ADR 0010](../adr/0010-file-attente.md)) ; la mesure porte donc sur les arrivées après l'ouverture.
- **Résultat mesuré** (12/12/2026, un seul poste) : ✅ 6 000 arrivées en une minute, services démarrés à froid : **0 inversion** entre l'heure d'arrivée et le rang, **0 inversion** entre le rang et l'ordre d'admission, aucun acheteur admis deux fois. Le premier essai avait trouvé des doubles admissions (deux tours d'admission en même temps) : le verrou est maintenant tenu pendant tout le tour (ADR 0010). Méthode : [load-tests](../../load-tests/README.md).

### Q13 — Robots et rejeu de jetons
- **Source** : robot ou acheteur malveillant
- **Stimulus** : 1 000 sessions ouvertes avec le même compte ; jeton d'admission expiré, falsifié ou émis pour un autre compte
- **Artefact** : passerelle, File d'attente, Réservation
- **Environnement** : pic de la mise en vente
- **Réponse** : une seule position par compte et par vente (une nouvelle entrée renvoie la position existante) ; jeton invalide refusé ; chaque tentative est journalisée et comptée dans une métrique
- **Mesure** : 1 000 sessions ramenées à 1 position ; 100 % des jetons invalides refusés
- **Résultat mesuré** (12/12/2026, script k6 « robot ») : ✅ 1 001 sessions du même compte ramenées à **1 position** (1 000 entrées en double) ; **1 200 sur 1 200** jetons d'admission invalides refusés (absent, illisible, falsifié, autre émetteur, expiré, autre compte), chacun journalisé avec son motif et compté dans la métrique `ticketrush.securite.refus`. Méthode : [load-tests](../../load-tests/README.md).
- **Remarque** : la création de nombreux comptes par un même robot n'est pas couverte par ce scénario (risque R14) ; elle est traitée dans le [modèle de menaces STRIDE](../securite/stride-acces.md) (limitation de débit par adresse, preuve de travail ou CAPTCHA).

## Fonctions de fitness

Trois fonctions de fitness vérifient en CI, à chaque pull request, que l'architecture garde ses propriétés :

| Fonction de fitness    | Propriété protégée                                   | Scénario | Job CI                       | Échoue quand                                                                                                  |
|------------------------|------------------------------------------------------|----------|------------------------------|---------------------------------------------------------------------------------------------------------------|
| Dépendances (ArchUnit) | Contextes indépendants, domaine sans infrastructure  | Q10      | Service Java                 | Un service dépend du code d'un autre contexte, ou son domaine dépend de l'infrastructure                      |
| Contrats d'événements  | Consommateurs non cassés par un producteur           | Q10      | Contrats d'événements        | Un exemple ne respecte pas son schéma, ou un schéma n'est plus compatible avec celui de la branche cible      |
| Performance            | Lecture du catalogue rapide malgré le pic (ADR 0011) | Q14      | Performance (Q14, catalogue) | À 50 lectures par seconde à travers la passerelle : p95 ≥ 300 ms, 1 % d'erreurs ou plus, lectures abandonnées |

La fonction de performance mesure Q14 parce que c'est le seul scénario de performance qui tient sur un runner : la lecture du catalogue est publique, sans jeton ni file d'attente, et ne demande que la passerelle, le catalogue et leurs dépendances. Q4 demande 50 000 jetons et le realm de test de charge, Q2 la réservation et les mêmes jetons : ils sont mesurés sur un poste ([rapport](../rapports/charge-et-resilience.md)). Elle ne mesure pas la fraîcheur de 5 s de Q14 : la durée de vie de la fiche en cache est vérifiée par le test `la_fiche_est_lue_dans_le_cache_pendant_5_s_au_plus` de `CatalogueIntegrationTest`.

Elle détecte une **régression**, elle ne prouve pas que Q14 tient au pic. Chaque pull request est comparée au même seuil, avec la même charge légère ; 50 lectures par seconde sont loin de 50 000 visiteurs, et le runner partage ses processeurs entre k6 et toute la pile (risque R1). Le seuil reprend la mesure de Q14, 300 ms, alors qu'un essai local limité à 2 processeurs donne un p95 de 13 à 24 ms : cette marge absorbe le bruit d'un runner partagé (dette D17), et le job échoue quand la lecture devient environ dix fois plus lente. Un essai avec Redis arrêté l'a fait échouer (p95 de 447 ms, 22 lectures abandonnées) ; un essai avec les threads virtuels réactivés sur la passerelle ([ADR 0008](../adr/0008-technologie-passerelle.md)) est passé : ce ralentissement n'apparaît qu'à forte concurrence. Méthode et résultats : [`load-tests/`](../../load-tests/README.md).
