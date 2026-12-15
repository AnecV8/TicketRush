# Runbook : que faire quand une alerte arrive

Ce document dit, pour chaque alerte de [`observabilite/grafana/alertes.yaml`](../observabilite/grafana/alertes.yaml), comment trouver le service en cause, le remettre en marche et vérifier que c'est fini. Les alertes et leurs seuils sont décrits dans la [section 8](arc42/08-concepts-transverses.md#alertes). L'objectif est celui de Q8 : nommer le service en cause en moins d'une minute ([section 10](arc42/10-qualite.md)).

Toutes les commandes se lancent à la racine du dépôt. Les conteneurs s'appellent `ticketrush-<service>-1`.

## Où lire les alertes

| Quoi                                   | Adresse                                      |
|----------------------------------------|----------------------------------------------|
| Courriels d'alerte (Mailpit)           | http://localhost:8025                        |
| Liste des alertes dans Grafana         | http://localhost:3000/alerting/list          |
| Tableau de bord « vente en direct »    | http://localhost:3000/d/ticketrush-vente     |
| Traces (Tempo) et journaux (Loki)      | http://localhost:3000/explore                |

Le sujet du courriel donne le nom de l'alerte, puis ses labels : la gravité, le service en cause et le SLO concerné.

## Premiers gestes, pour toute alerte

1. **Plusieurs alertes pour une même panne : commencer par celle qui nomme un service.** Catalogue arrêté sur une copie (14/12/2026), trois courriels sont arrivés en 17 s : « Budget d'erreur de la passerelle consommé trop vite », puis « Service muet » (`catalogue`), puis « Erreurs serveur au-dessus du SLO » (`catalogue`). Les deux dernières nomment le catalogue ; le budget n'en est que la conséquence.
2. **Voir l'état des conteneurs** :

   ```powershell
   docker compose ps -a
   ```

   `docker compose ps` seul ne montre pas un conteneur arrêté : il disparaît de la liste. Avec `-a`, il apparaît `Exited`. Le conteneur `topics` est toujours `Exited (0)` : c'est normal, il ne sert qu'au démarrage ([section 7](arc42/07-vue-deploiement.md)).
3. **Un conteneur `Exited (137)`** a été tué : par `docker kill`, ou parce qu'il a dépassé sa limite de mémoire (512 Mo pour un service Java). Pour savoir lequel :

   ```powershell
   docker inspect -f '{{.State.OOMKilled}}' ticketrush-catalogue-1
   ```

   `true` : manque de mémoire, regarder le panneau « Mémoire JVM utilisée, par instance » avant de relancer.
4. **Lire ses journaux** :

   ```powershell
   docker compose logs --tail 50 catalogue
   ```

5. **Après la correction**, le courriel « [RESOLVED] » de chaque alerte confirme le retour à la normale.

## Par alerte

### Service muet depuis plus de 30 s

**Ce que ça veut dire** : le service nommé n'a envoyé aucune métrique depuis 30 s. Il est arrêté, ou bloqué au point de ne plus rien envoyer.

**Vérifier** :

- `docker compose ps -a` : le service est `Exited`, ou `unhealthy`.
- Pendant la panne, la passerelle répond 502 en 2 s pour les routes de ce service. Les autres routes continuent de répondre.

**Corriger** :

```powershell
docker compose up -d --wait catalogue
```

Sur la copie, le catalogue était de nouveau prêt 23 s plus tard, et la route `/api/catalogue/**` répondait 200.

**Confirmer** : le courriel « [RESOLVED] Service muet » arrive quand le service renvoie des métriques (environ 1 min après l'avoir relancé, mesuré le 14/12/2026).

Un service arrêté volontairement reste signalé muet pendant 30 min ([section 8](arc42/08-concepts-transverses.md#alertes)) : l'alerte ne signale pas une nouvelle panne.

### Erreurs serveur au-dessus du SLO, par service

**Ce que ça veut dire** : plus de 1 % des requêtes d'une route de la passerelle finissent en 5xx. Le label `service` dit quelle route.

**Vérifier** :

1. Panneau « Erreurs serveur (5xx), par service » : la série « *service*, via la passerelle » montre les 5xx reçues par les clients ; la série au nom du service montre celles qu'il renvoie lui-même.
2. Dans http://localhost:3000/explore, choisir **Tempo**, puis la requête TraceQL :

   ```text
   { status = error }
   ```

   La trace en erreur la plus récente montre l'appel qui échoue et son exception. Catalogue arrêté, les traces `GET /api/catalogue/**` de la passerelle durent 2 s : c'est le délai de connexion ; l'exception est une erreur de connexion vers `catalogue`. Le service est arrêté : suivre « Service muet ».
3. Si le service tourne, ses journaux (`docker compose logs --tail 50 <service>`) donnent la cause.

Si PostgreSQL, Redis ou Redpanda est arrêté, les services qui en dépendent restent `healthy` mais leurs requêtes échouent : l'alerte « Composant d'infrastructure muet » nomme alors le composant, suivre sa procédure.

### Budget d'erreur de la passerelle consommé trop vite

**Ce que ça veut dire** : à ce rythme, le budget d'erreur de l'heure serait épuisé en 6 min. L'alerte regarde toute la passerelle, sans nommer de service.

**Vérifier** : elle arrive presque toujours avec « Erreurs serveur au-dessus du SLO » ou « Service muet », qui nomment le service : les suivre. Sinon, le panneau « Erreurs serveur (5xx), par service » montre quelles routes renvoient des 5xx.

### Latence p95 de la passerelle au-dessus de 1 s, par service

**Ce que ça veut dire** : depuis 1 min, 5 % des requêtes vers le service nommé prennent plus de 1 s.

**Vérifier** :

1. Panneaux « Latence p95, par service », « Mémoire JVM utilisée, par instance » et « Connexions PostgreSQL en attente, par service ».
2. La mémoire des conteneurs :

   ```powershell
   docker stats --no-stream
   ```

**Causes connues** ([`load-tests/`](../load-tests/README.md)) :

- **Juste après le démarrage**, les JVM ne sont pas encore optimisées : un premier essai à 6 000 arrivées par minute a donné un p95 de 16,9 s, contre 348 ms sur des services déjà chauds. Attendre quelques minutes.
- **Une charge au-delà de ce que le poste tient** (Q4) : la latence redescend quand la charge baisse. Il n'y a rien à corriger pendant la vente.
- **Un service près de sa limite de mémoire** (512 Mo) : le relancer avec `docker compose up -d --wait <service>`.

### Délai p95 de l'analytique au-dessus de 4 s

**Ce que ça veut dire** : une vente met plus de 4 s à apparaître sur le tableau de bord de l'organisateur (Q6).

**Vérifier** :

1. Panneaux « Délai entre une vente et son affichage, p95 », « Événements écartés par l'analytique, par motif » et « Ventes comptées par l'analytique, par seconde ».
2. Le retard de lecture de l'analytique dans Redpanda (colonne `LAG`) :

   ```powershell
   docker compose exec redpanda rpk group describe analytique
   ```

3. `docker compose ps -a analytique` et ses journaux.

**Corriger** : si l'analytique était arrêtée, la relancer (`docker compose up -d --wait analytique`). Elle reprend là où elle s'était arrêtée et rattrape son retard (Q9) : le `LAG` doit redescendre à 0. Un événement illisible ne bloque rien : il est rangé dans la table `evenement_rejete` et compté dans « Événements écartés ».

### Composant d'infrastructure muet depuis plus de 30 s

**Ce que ça veut dire** : PostgreSQL, Redis ou Redpanda (label `service`) n'a pas répondu au collecteur depuis 30 s. Les services qui en dépendent restent `healthy`, mais leurs requêtes échouent : des alertes sur les 5xx peuvent suivre, elles en sont la conséquence.

**Vérifier** :

```powershell
docker compose ps -a postgres
```

Le composant est `Exited`, ou absent de `docker compose ps`. Ses journaux : `docker compose logs --tail 50 postgres`.

**Corriger** : le redémarrer, puis attendre que tous les services soient prêts.

```powershell
docker compose start postgres
```

```powershell
docker compose up -d --wait
```

Remplacer `postgres` par `redis` ou `redpanda` selon le composant nommé. Mesuré le 14/12/2026 sur une copie : prêt en 7 s pour PostgreSQL et Redis, 12 s pour Redpanda.

**Confirmer** : le courriel « [RESOLVED] » arrive environ 1 min après le redémarrage. Redpanda redémarré, les services reprennent leur lecture là où ils l'avaient laissée ; l'analytique rattrape son retard (Q9).

### Prestataire de paiement muet depuis plus de 30 s

**Ce que ça veut dire** : `paiement-simule` n'a pas répondu au collecteur depuis 30 s. Les acheteurs peuvent encore réserver, mais pas payer : la réservation répond 503 « Paiement momentanément indisponible », et les places restent bloquées pour l'acheteur jusqu'à l'expiration de sa réservation ([ADR 0014](adr/0014-saga-paiement.md)).

**Vérifier** :

```powershell
docker compose ps -a paiement-simule
```

**Corriger** :

```powershell
docker compose start paiement-simule
```

**Confirmer** : un nouveau paiement répond 200, ou 402 s'il est refusé (10 % des cas par défaut), et le courriel « [RESOLVED] » arrive. Mesuré le 15/12/2026 sur une copie : courriel d'alerte 37 s après l'arrêt, prestataire prêt en 7 s, « [RESOLVED] » 27 s après la commande de redémarrage.

### Application web injoignable

**Ce que ça veut dire** : l'application web (nginx) ne répond plus en 2xx depuis 20 s, alors qu'elle répondait avant. Les acheteurs ne peuvent plus ouvrir le site ; l'API, elle, peut encore répondre.

**Vérifier** :

```powershell
docker compose ps -a frontend
```

```powershell
docker compose logs --tail 50 frontend
```

**Corriger** :

```powershell
docker compose up -d --wait frontend
```

## Sans alerte

- **« Aucune vente programmée » (404) à l'entrée de la file, juste après le démarrage** : vérifier que les topics ont leurs 3 partitions.

  ```powershell
  docker compose exec redpanda rpk topic list
  ```

  `catalogue.evenements`, `file-attente.evenements` et `reservation.evenements` doivent avoir `3` dans la colonne `PARTITIONS`, et `docker compose ps -a topics` doit montrer `Exited (0)`.
- **Aucun courriel alors que Grafana montre une alerte** : vérifier que Mailpit tourne (`docker compose ps -a courriel`).
- **Une alerte ne se déclenche pas comme prévu** : on modifie `observabilite/grafana/alertes.yaml`, jamais Grafana, puis `docker compose restart observabilite`.

## Après l'incident

Si l'incident a épuisé le budget d'erreur d'un SLO, ou si une panne injectée a montré un défaut d'architecture, il fait l'objet d'un post-mortem : voir [`post-mortem/`](post-mortem/README.md).
