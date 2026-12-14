# ADR 0012 — Application web : l'API appelée par la même origine, jetons en mémoire

Statut : Accepté

Date : 2026-12-14

Scénario(s) de qualité concerné(s) : Q4, Q5, Q11

## Contexte
L'application web React ([ADR 0003](0003-stack-technique.md)) tourne sur `localhost:5173`, la passerelle sur `localhost:8080` et Keycloak sur `localhost:8180`. Pour un navigateur, ce sont trois origines différentes : il bloque les appels d'une page vers une autre origine, sauf si celle-ci l'autorise par CORS.

Les appels à l'API portent le jeton d'accès, et ceux de la réservation le jeton d'admission ([ADR 0006](0006-securite-oidc-jetons-signes.md)) : il faut décider où l'application les garde. La connexion passe par le client public `ticketrush-web` du realm (code d'autorisation avec PKCE). Le tableau de bord de l'organisateur reçoit un flux SSE de longue durée ([ADR 0007](0007-traitement-flux-analytique.md)). Au pic, 50 000 acheteurs interrogent la file d'attente (Q4).

## Décision
L'application appelle l'API **par sa propre origine** : elle renvoie elle-même `/api/**` vers la passerelle, par le proxy de Vite en développement et par nginx dans son conteneur. La passerelle n'ouvre pas CORS. La connexion se fait avec la bibliothèque `keycloak-js` (PKCE), et les jetons restent **en mémoire**, renouvelés avant chaque appel s'ils expirent dans moins de 30 s.

## Alternatives écartées
- **CORS sur la passerelle** : une règle de sécurité de plus à tenir dans la passerelle, et une requête `OPTIONS` de vérification à la première consultation de chaque adresse (le navigateur garde ensuite la réponse en cache, `Access-Control-Max-Age`). C'est une configuration à maintenir sans rien gagner, puisque l'application peut tout servir par une seule origine.
- **Application servie par la passerelle** : la passerelle, déjà le goulot du pic (Q4, [ADR 0008](0008-technologie-passerelle.md)), servirait aussi les fichiers statiques, et chaque modification de l'interface redéploierait le point d'entrée de l'API.
- **Jetons dans le `localStorage`** : ils survivent au rechargement de la page, mais un script injecté (XSS) peut les lire et les envoyer ailleurs.

## Conséquences
- **+** Aucune règle CORS ni requête `OPTIONS` : le navigateur ne voit qu'une origine pour l'application et l'API (Q5).
- **+** La passerelle reste le seul point d'entrée de l'API et la seule à vérifier les jetons ; l'application ne fait que les transporter. Masquer un écran selon le rôle n'est qu'un confort d'affichage (Q5).
- **+** nginx ne met pas le flux SSE en mémoire tampon (`proxy_buffering off`) : le tableau de bord reçoit chaque vente dès son envoi.
- **+** Le conteneur `frontend` se lance avec les autres services, en une commande (Q11).
- **−** Un saut réseau de plus (nginx) devant la passerelle, et un conteneur de plus.
- **−** Le port 5173 est fixé par le client Keycloak : le conteneur et `npm run dev` ne peuvent pas tourner en même temps.
- **−** Jetons en mémoire : un rechargement de la page les perd. L'application redemande alors la session à Keycloak sans redirection visible (`check-sso`), ce qui suppose que Keycloak et l'application partagent le même site (vrai pour `localhost`) ; avec des domaines différents en production, il faudra revoir ce mécanisme.
