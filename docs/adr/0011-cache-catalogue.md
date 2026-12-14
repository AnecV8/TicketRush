# ADR 0011 — Catalogue : modèle de lecture séparé (CQRS) et cache Redis

Statut : Accepté

Date : 2026-12-12, révisé le 2026-12-14 (revue ATAM, action V3 : le sujet demande un modèle de lecture séparé)

Scénario(s) de qualité concerné(s) : Q14

## Contexte
Pendant le pic, 50 000 acheteurs consultent la fiche du spectacle en même temps (Q14 : p95 < 300 ms). Chaque consultation lit PostgreSQL et regroupe jusqu'à 5 000 places par catégorie. PostgreSQL est partagé par plusieurs services, chacun dans son schéma ([ADR 0004](0004-decoupage-services.md)) : une charge de lecture du catalogue au pic ralentirait aussi la réservation.

Or ces données changent rarement (l'organisateur programme ou modifie un spectacle) et sont lues massivement. Q14 fixe aussi la fraîcheur : une modification de l'organisateur doit être visible en moins de 5 s.

Les deux usages n'ont pas les mêmes besoins : l'écriture crée un agrégat avec toutes ses places (jusqu'à 5 000, que la réservation reprend une par une) ; la lecture n'a besoin que d'un résumé par catégorie, et de la recherche par date, lieu et artiste. Le sujet demande un modèle de lecture séparé (CQRS).

## Décision
**1. CQRS : deux modèles dans le schéma du catalogue.**

- **Modèle d'écriture** : l'agrégat `Spectacle` et ses règles, tables `spectacle` et `place`. On n'y lit pas.
- **Modèle de lecture** : table `spectacle_lecture`, une ligne par spectacle, avec ses catégories déjà résumées (nom, prix, nombre de places) en JSON. Une lecture est une requête simple, sans jointure ni regroupement des places.
- **Projection** : elle transforme l'événement `VenteProgrammee` en ligne de lecture, **dans la même transaction** que l'écriture. La lecture n'a donc jamais de retard sur l'écriture, et les deux modèles ne peuvent pas diverger.

**2. Cache.** Les lectures sont mises en cache dans **Redis**, déjà présent dans la pile ([ADR 0003](0003-stack-technique.md)), selon le pattern **cache-aside** :

1. Une consultation (liste des spectacles à venir, fiche d'un spectacle) lit d'abord le cache. Si la donnée n'y est pas, elle lit le modèle de lecture et la met en cache. La recherche filtre la liste en cache.
2. Chaque donnée en cache expire après **5 s** : une modification est donc visible en moins de 5 s (Q14).
3. Programmer un spectacle vide la liste en cache, une fois la transaction validée : le nouveau spectacle apparaît tout de suite. Un spectacle inconnu n'est pas mis en cache.
4. Si Redis est lent ou en panne (délai de 200 ms), l'erreur est journalisée et la consultation lit PostgreSQL : le cache accélère, mais n'est jamais indispensable.

## Alternatives écartées
- **Lire le modèle d'écriture** (version précédente de cet ADR) : chaque lecture hors cache regroupe jusqu'à 5 000 places par catégorie, et l'agrégat doit servir aussi aux besoins de l'affichage et de la recherche.
- **Projection asynchrone par Redpanda** (le catalogue consomme son propre topic, comme dans le schéma du cours) : la lecture aurait quelques secondes de retard, et il faudrait un consommateur de plus à surveiller. Les écritures sont rares : la même transaction suffit.
- **Base de lecture séparée** (Elasticsearch, ou Redis comme base principale) : une technologie de plus à exploiter, pour quelques centaines de spectacles.
- **Cache en mémoire dans chaque instance** : pas d'aller-retour réseau, mais chaque instance a sa propre copie. Un nouveau spectacle ne serait vidé que dans l'instance qui l'a reçu, et chaque instance interrogerait PostgreSQL de son côté.
- **Pas de cache** : chaque consultation interroge PostgreSQL. À mesurer, mais c'est la base partagée qui encaisserait le pic.

## Conséquences
- **+** Une lecture hors cache lit une ligne par spectacle, sans regrouper les places (Q14).
- **+** L'affichage et la recherche évoluent dans le modèle de lecture, sans toucher à l'agrégat ni à ses règles.
- **−** Deux modèles à tenir : chaque nouvelle écriture (modifier ou annuler un spectacle) devra aussi être projetée. Le test d'intégration vérifie que la ligne de lecture existe dès la programmation.
- **−** La projection ajoute une insertion à la programmation, négligeable devant les 5 000 places.
- **+** Au pic, le modèle de lecture est lu au plus une fois toutes les 5 s pour chaque donnée, quel que soit le nombre d'acheteurs.
- **+** La fraîcheur demandée par Q14 est garantie par la durée de vie du cache.
- **+** Une panne de Redis ne bloque pas la consultation (test `CatalogueSansRedisTest`).
- **−** Une donnée peut avoir jusqu'à 5 s de retard. C'est acceptable pour une fiche de spectacle ; les places encore disponibles ne viennent pas du catalogue mais de la réservation.
- **−** Le catalogue dépend aussi de Redis pour être rapide : si Redis tombe pendant le pic, toute la charge revient sur PostgreSQL.
- **−** Redis en panne franche (connexion refusée) est détecté tout de suite. Redis **lent** est pire : chaque consultation peut attendre jusqu'à 200 ms en lecture, puis 200 ms en écriture, avant de lire PostgreSQL, ce qui dépasse les 300 ms de Q14. Le délai de 200 ms est un compromis, à ajuster après mesure.
- **−** Le gain reste à mesurer avec k6 (seuil de Q14) ; sur un seul poste, la passerelle sature avant (section 10, Q4).
