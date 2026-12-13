# ADR 0006 — Sécurité : OpenID Connect avec Keycloak, jetons signés vérifiés à la passerelle et dans chaque service

Statut : Proposé

Date : 2026-12-12

Scénario(s) de qualité concerné(s) : Q2, Q5, Q12, Q13

## Contexte
Deux jetons circulent dans TicketRush, pour deux questions différentes :

- **Qui est l'utilisateur ?** Acheteurs et organisateurs se connectent, et chaque appel à l'API doit prouver leur identité et leur rôle. Une requête sans jeton valide doit être refusée avant d'atteindre un service (Q5).
- **A-t-il passé la file d'attente ?** Un acheteur admis reçoit un jeton d'admission, limité dans le temps et lié à son compte et à une vente. Sans lui, aucune réservation n'est possible (Q12) ; un jeton expiré, falsifié ou présenté par un autre compte est refusé à 100 % (Q13).

Ces contrôles tournent pendant le pic : ils ne doivent pas ajouter d'appel réseau à chaque réservation, qui doit rester sous 1 s au p95 (Q2), ni faire dépendre la réservation de la disponibilité de Keycloak ou de la file d'attente.
L'identité est un sous-domaine générique ([carte de contexte](../domaine/carte-de-contexte.md)) : on utilise un produit existant, Keycloak, déjà présent dans [`docker-compose.yml`](../../docker-compose.yml).
L'[ADR 0004](0004-decoupage-services.md) fait de la passerelle le seul point d'entrée HTTP ; l'[ADR 0003](0003-stack-technique.md) prévoit que chaque service soit aussi un serveur de ressources OAuth2. Cet ADR tranche entre les deux, et fixe qui vérifie le jeton d'admission (point chaud H4 de l'[Event Storming](../domaine/event-storming-acces.md)).

## Décision

### 1. Identité : OpenID Connect avec Keycloak
- Keycloak est le seul fournisseur d'identité. Le realm `ticketrush` (clients, rôles `acheteur` et `organisateur`, comptes de test) est exporté en JSON dans le dépôt et importé au démarrage : il n'est plus configuré à la main (dette D2).
- L'application web utilise le flux **code d'autorisation avec PKCE** (OAuth 2.1) : elle ne voit jamais le mot de passe, et le code intercepté est inutilisable sans le `code_verifier`.
- Le jeton d'accès est un JWT signé par Keycloak (RS256), de courte durée (5 min), renouvelé par jeton de rafraîchissement.

### 2. Jeton d'accès : vérifié deux fois (défense en profondeur)
- **La passerelle** vérifie la signature, l'expiration, l'émetteur et l'audience de chaque jeton, et refuse en 401 sans transmettre la requête (Q5). Seules les routes de lecture du catalogue sont publiques.
- **Chaque service** vérifie à nouveau le jeton transmis par la passerelle (Spring Security, serveur de ressources OAuth2) et contrôle le rôle demandé par l'opération : par exemple, seul un organisateur programme une vente. Aucun service ne fait confiance à une requête parce qu'elle vient du réseau interne (zéro confiance).
- Les clés publiques de Keycloak sont récupérées une fois (point JWKS) puis gardées en cache : la vérification est locale, sans appel réseau par requête (Q2).

### 3. Jeton d'admission : signé par la file d'attente, vérifié par la passerelle et par la réservation
- La file d'attente émet un JWT signé avec **sa propre clé privée** (ES256), qu'elle est la seule à détenir. Il contient : le compte (`sub`, identique à celui du jeton d'accès), la vente, une date d'expiration courte (valeur fixée par l'ADR de la file d'attente) et un identifiant unique (`jti`) pour la traçabilité.
- La passerelle et la réservation reçoivent seulement la **clé publique**, par configuration au démarrage. Elles vérifient signature, expiration, et que `sub` est le même compte que celui du jeton d'accès. La vente est vérifiée par la réservation seule, qui est la seule à savoir quelle vente est demandée.
- La passerelle refuse tôt les jetons invalides, ce qui protège la réservation pendant le pic. La réservation vérifie à nouveau, car c'est elle qui protège le stock (défense en profondeur).
- Pendant sa validité, le jeton peut servir à plusieurs tentatives du même compte (si une place vient d'être prise par un autre acheteur, l'acheteur en choisit une autre). Le nombre de places par compte est une règle de la réservation, pas du jeton.

### 4. Supervision et secrets
- Chaque refus est journalisé (motif, route, identifiant de trace, jamais le jeton lui-même, voir [section 8](../arc42/08-concepts-transverses.md)) et compté dans la métrique `ticketrush.securite.refus`, avec le motif comme seul attribut : `absent`, `expire`, `signature`, `audience`, `autre` pour le jeton d'accès, et `admission_absente`, `admission_illisible`, `admission_signature`, `admission_emetteur`, `admission_expiree`, `admission_autre_compte` pour le jeton d'admission. La liste est fermée (`MotifRefus` dans la passerelle), pour borner les valeurs de la métrique. Une hausse soudaine signale une attaque (Q13).
- Les clés privées et secrets sont injectés par variables d'environnement ou fichiers montés, jamais écrits dans le code.

## Alternatives écartées
- **Authentification développée nous-mêmes** (table des comptes, mots de passe hachés) : un sous-domaine générique, déjà résolu par des produits éprouvés ; l'écrire nous-mêmes ajoute un risque de sécurité sans rien apporter au métier.
- **Sessions côté serveur** (cookie et session en mémoire ou dans Redis) : les services ne seraient plus sans état, ce qui va contre la mise à l'échelle par ajout d'instances ([ADR 0005](0005-style-architectural.md), Q4, Q7), et chaque requête demanderait de lire la session.
- **Vérification du jeton d'accès à la passerelle seulement** : plus simple et un peu plus rapide, mais tout appel qui contourne la passerelle (port ouvert par erreur, autre service compromis) arrive sans contrôle. C'est une sécurité périmétrique, contraire au principe de zéro confiance.
- **Vérification du jeton d'accès dans les services seulement** : les requêtes non authentifiées consomment les ressources des services au pic, alors que Q5 exige un refus avant le service.
- **Jeton d'admission signé par un secret partagé (HMAC)** : la passerelle et la réservation, qui doivent seulement vérifier, pourraient aussi fabriquer des jetons ; une fuite dans l'un des trois services suffirait à faire entrer n'importe qui (contraire au moindre privilège).
- **Jeton d'admission opaque, vérifié dans Redis** (un identifiant aléatoire, et la réservation consulte les données de la file) : un appel par réservation au pic (Q2), et la réservation lirait les données d'un autre service, ce qu'interdit l'[ADR 0004](0004-decoupage-services.md).
- **Admission ajoutée comme attribut du jeton d'accès Keycloak** : Keycloak devrait connaître l'état de la file d'attente, ce qui mélange un sous-domaine générique et un sous-domaine cœur ; et la durée de vie du jeton d'accès ne correspond pas à celle de l'admission.

## Conséquences
- **+** Q5 se teste simplement en CI : une requête sans jeton, avec un jeton expiré ou signé par une autre clé reçoit 401 de la passerelle, et le service ne voit rien passer.
- **+** Aucun appel réseau pour vérifier un jeton : une panne de Keycloak ou de la file d'attente n'empêche pas un acheteur déjà connecté et déjà admis de réserver, et la vérification ne rallonge pas la réservation (Q2).
- **+** Seule la file d'attente peut fabriquer un jeton d'admission : passer devant la file demande de voler sa clé privée, pas seulement d'intercepter un jeton (Q12, Q13).
- **+** Défense en profondeur : passerelle, puis service, puis règles de la réservation ; une erreur de configuration de la passerelle ne suffit pas à ouvrir le stock.
- **−** Un JWT ne se révoque pas avant son expiration : un jeton volé reste utilisable jusqu'à la fin de sa durée. D'où des durées courtes (5 min pour l'accès, quelques minutes pour l'admission).
- **−** Keycloak devient un point sensible : s'il tombe, plus personne ne peut se connecter. Les acheteurs se connectent avant l'ouverture (salle d'attente), ce qui limite l'effet au pic ; en local, Keycloak reste une seule instance (dette D2).
- **−** Deux vérifications du même jeton : un peu de code en double entre la passerelle et la réservation, accepté plutôt qu'une bibliothèque commune qui couplerait les services.
- **−** Écarts assumés avec le zéro confiance en local, à inscrire au registre de la dette avec le code : échanges internes en HTTP sans TLS mutuel, Redpanda sans authentification des services, paire de clés de test du jeton d'admission versionnée dans le dépôt.
- **Point de sensibilité** : la durée de vie du jeton d'admission. Trop courte, des acheteurs admis perdent leur tour pendant le paiement ; trop longue, un jeton volé ou partagé sert plus longtemps (Q13).
- La protection contre la création de nombreux comptes par un robot (limitation de débit, preuve de travail) et le [modèle de menaces STRIDE](../securite/stride-acces.md) sont traités séparément.
