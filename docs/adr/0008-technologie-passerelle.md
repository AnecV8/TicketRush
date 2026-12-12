# ADR 0008 — Passerelle d'API avec Spring Cloud Gateway en version servlet

Statut : Proposé

Date : 2026-12-12

Scénario(s) de qualité concerné(s) : Q4, Q5, Q13

## Contexte

L'[ADR 0004](0004-decoupage-services.md) fait de la passerelle la seule porte d'entrée du système, et l'[ADR 0006](0006-securite-oidc-jetons-signes.md) lui confie la vérification du jeton d'accès : une requête sans jeton valide est refusée en 401 avant d'atteindre un service (Q5). Elle vérifiera aussi le jeton d'admission émis par la file d'attente (Q12, Q13).

La passerelle se trouve sur le chemin de chaque requête, y compris au pic d'ouverture des ventes (Q4 : 50 000 arrivées par minute). Elle doit donc :
- router vers quatre services selon le chemin, avec des adresses fixées par configuration ;
- vérifier un JWT localement, sans appel réseau par requête ;
- tenir beaucoup de connexions simultanées, dont la plupart attendent la réponse d'un service ;
- être tracée comme les autres services (section 8), et testée en CI sans conteneur.

L'[ADR 0003](0003-stack-technique.md) fixe Java 21 et Spring Boot pour les services, et le [gabarit de service](../../src/gabarit-service/README.md) fournit le socle commun : Tomcat, threads virtuels, agent OpenTelemetry, ArchUnit.

## Décision

La passerelle est un service Spring Boot créé à partir du gabarit, avec **Spring Cloud Gateway en version servlet** (*Server WebMVC*, Spring Cloud 2026.0.0, compatible Spring Boot 4.2).

- Les routes sont déclarées dans `application.yaml`, et l'adresse de chaque service vient d'une variable d'environnement.
- La vérification du jeton utilise Spring Security en serveur de ressources OAuth2, comme dans les autres services.
- Les threads virtuels de Java 21 (activés par le gabarit) absorbent l'attente des réponses : une requête en attente occupe un thread virtuel, peu coûteux, et non un thread du système.
- Un service injoignable donne 502 au format Problem Details (RFC 9457), sans exposer son adresse interne.

## Alternatives écartées

- **Spring Cloud Gateway en version réactive (WebFlux, Netty)** : c'est la version historique et la plus utilisée. Mais elle impose la programmation réactive (`Mono`, `Flux`) et une configuration de sécurité différente (`SecurityWebFilterChain`). La passerelle serait alors le seul service de l'équipe à sortir du socle commun du gabarit. Les threads virtuels donnent un débit comparable pour des requêtes qui attendent surtout le réseau, avec un code bloquant plus simple à lire et à tester.
- **Passerelle dédiée (Kong, Traefik, NGINX, Envoy)** : très performante, mais c'est une technologie de plus à apprendre et à exploiter. Sa configuration n'est pas du Java : elle échapperait aux tests JUnit et à ArchUnit. La vérification du jeton passerait par des extensions, propres à chaque produit. Le gain de performance n'est pas démontré pour notre charge.
- **Proxy écrit à la main** (contrôleur qui retransmet les requêtes) : il faudrait réécrire ce que fournit déjà Spring Cloud Gateway (en-têtes, corps en flux, délais, erreurs), avec un risque de défauts sur un composant critique.
- **Pas de passerelle, chaque service exposé directement** : chaque service reste protégé, puisqu'il vérifie le jeton lui-même (ADR 0006). Mais le client devrait connaître l'adresse de chaque service, il n'y aurait plus de point unique pour refuser tôt un robot (Q13), et la file d'attente ne pourrait plus imposer son contrôle d'admission à l'entrée.

## Conséquences

- **+** Même socle que les autres services : gabarit, Spring Security, OpenTelemetry, ArchUnit, test en CI. Rien de nouveau à apprendre pour l'équipe.
- **+** Le scénario Q5 est vérifié automatiquement : `ScenarioQ5Test` remplace Keycloak et les services par un faux serveur HTTP, et tourne en CI sans conteneur.
- **+** La passerelle ne garde aucun état : on peut lancer plusieurs instances derrière un répartiteur de charge.
- **+** Spring Cloud Gateway fournit des filtres prêts à l'emploi (réécriture de chemin, délais, limitation de débit) qui pourront servir à Q13, à évaluer le moment venu.
- **−** La version servlet est plus récente que la version réactive : moins d'exemples en ligne, et certains filtres de la version réactive n'y existent pas.
- **−** La passerelle reste un point de passage obligé. Si elle tombe, tout le système est injoignable, d'où la nécessité de plusieurs instances hors du poste local.
- **−** Sa tenue au pic de Q4 n'est pas encore mesurée. Le test de charge k6 confirmera ou non ce choix ; s'il échoue, la version réactive ou une passerelle dédiée redeviennent des options.
