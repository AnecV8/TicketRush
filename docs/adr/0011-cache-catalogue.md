# ADR 0011 — Mettre en cache la consultation du catalogue dans Redis

Statut : Proposé

Date : 2026-12-12

Scénario(s) de qualité concerné(s) : Q14

## Contexte
Pendant le pic, 50 000 acheteurs consultent la fiche du spectacle en même temps (Q14 : p95 < 300 ms). Chaque consultation lit PostgreSQL et regroupe jusqu'à 5 000 places par catégorie. PostgreSQL est partagé par plusieurs services, chacun dans son schéma ([ADR 0004](0004-decoupage-services.md)) : une charge de lecture du catalogue au pic ralentirait aussi la réservation.

Or ces données changent rarement (l'organisateur programme ou modifie un spectacle) et sont lues massivement. Q14 fixe aussi la fraîcheur : une modification de l'organisateur doit être visible en moins de 5 s.

## Décision
Le catalogue met ses lectures en cache dans **Redis**, déjà présent dans la pile ([ADR 0003](0003-stack-technique.md)), selon le pattern **cache-aside** :

1. Une consultation (liste des spectacles à venir, fiche d'un spectacle) lit d'abord le cache. Si la donnée n'y est pas, elle lit PostgreSQL et la met en cache.
2. Chaque donnée en cache expire après **5 s** : une modification est donc visible en moins de 5 s (Q14).
3. Programmer un spectacle vide la liste en cache, une fois la transaction validée : le nouveau spectacle apparaît tout de suite. Un spectacle inconnu n'est pas mis en cache.
4. Si Redis est lent ou en panne (délai de 200 ms), l'erreur est journalisée et la consultation lit PostgreSQL : le cache accélère, mais n'est jamais indispensable.

## Alternatives écartées
- **CQRS avec un modèle de lecture séparé** (une base de lecture mise à jour par les événements du catalogue) : c'est la solution du cours quand lecture et écriture ont des modèles très différents. Ici, le modèle est le même et les écritures sont rares : un second modèle à synchroniser serait plus complexe pour le même gain qu'un cache.
- **Cache en mémoire dans chaque instance** : pas d'aller-retour réseau, mais chaque instance a sa propre copie. Un nouveau spectacle ne serait vidé que dans l'instance qui l'a reçu, et chaque instance interrogerait PostgreSQL de son côté.
- **Pas de cache** : chaque consultation interroge PostgreSQL. À mesurer, mais c'est la base partagée qui encaisserait le pic.

## Conséquences
- **+** Au pic, PostgreSQL est lu au plus une fois toutes les 5 s pour chaque donnée, quel que soit le nombre d'acheteurs.
- **+** La fraîcheur demandée par Q14 est garantie par la durée de vie du cache.
- **+** Une panne de Redis ne bloque pas la consultation (test `CatalogueSansRedisTest`).
- **−** Une donnée peut avoir jusqu'à 5 s de retard. C'est acceptable pour une fiche de spectacle ; les places encore disponibles ne viennent pas du catalogue mais de la réservation.
- **−** Le catalogue dépend aussi de Redis pour être rapide : si Redis tombe pendant le pic, toute la charge revient sur PostgreSQL.
- **−** Redis en panne franche (connexion refusée) est détecté tout de suite. Redis **lent** est pire : chaque consultation peut attendre jusqu'à 200 ms en lecture, puis 200 ms en écriture, avant de lire PostgreSQL, ce qui dépasse les 300 ms de Q14. Le délai de 200 ms est un compromis, à ajuster après mesure.
- **−** Le gain reste à mesurer avec k6 (seuil de Q14) ; sur un seul poste, la passerelle sature avant (section 10, Q4).
