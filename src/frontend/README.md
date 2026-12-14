# Application web

Application React construite avec Vite ([ADR 0003](../../docs/adr/0003-stack-technique.md)). Elle appelle l'API par sa propre origine, sans CORS ([ADR 0012](../../docs/adr/0012-frontend-meme-origine.md)).

## Lancer

- **Avec les autres services** : `docker compose up -d frontend`, puis http://localhost:5173. nginx sert l'application et renvoie `/api/**` vers la passerelle.
- **En développement** (rechargement à chaud) : arrêter le conteneur `frontend`, puis

  ```powershell
  cd src/frontend
  npm install
  npm run dev
  ```

  Vite renvoie `/api/**` vers `http://localhost:8080`. Si la passerelle est publiée sur un autre port, le donner dans `TICKETRUSH_PASSERELLE_URL`.

Comptes de test du realm : `acheteur1` et `organisateur1`, mot de passe identique au nom (dette D12). Leur identifiant (`sub`) est fixé dans le realm : quand le conteneur Keycloak est recréé, les spectacles d'`organisateur1` restent les siens.

## Ce que fournit la base

| Fichier                  | Rôle                                                                                                          |
|--------------------------|---------------------------------------------------------------------------------------------------------------|
| `src/auth/keycloak.js`   | Connexion avec le client `ticketrush-web` (code d'autorisation + PKCE) ; jetons en mémoire                    |
| `src/auth/Session.jsx`   | `useSession()` : connecté ou non, nom, rôles, `seConnecter()`, `seDeconnecter()`                              |
| `src/auth/ExigeRole.jsx` | `<ExigeRole role="organisateur">` : écran réservé à un rôle (affichage seulement, la passerelle revérifie)    |
| `src/api/client.js`      | `appelerApi(chemin, { methode, corps, jetonAdmission })` : jeton renouvelé et ajouté, erreurs 401, 403 et 502 |
| `src/App.jsx`            | En-tête et routes : chaque écran y ajoute la sienne                                                           |

## Écrans

| Route                                    | Écran                                                                                                              |
|------------------------------------------|--------------------------------------------------------------------------------------------------------------------|
| `/`                                      | Spectacles à venir et recherche par date, lieu et artiste (critères dans l'adresse : `/?lieu=paris`)               |
| `/spectacles/{spectacleId}`              | Fiche d'un spectacle : artiste, salle, date, plan de salle (catégories, prix, places), lien vers la file d'attente |
| `/ventes/{spectacleId}/file`             | File d'attente (rôle `acheteur`) : entrée, position et attente estimée, puis lien vers la réservation              |
| `/ventes/{spectacleId}/reservation`      | Réservation (écran de Sihem, à venir)                                                                              |
| `/organisateur`                          | Mes ventes (rôle `organisateur`) : ses spectacles seulement, lus dans l'analytique                                 |
| `/organisateur/spectacles/{spectacleId}` | Tableau de bord en direct (rôle `organisateur`) : ventes, catégories, file d'attente, dernières minutes (ADR 0007) |

La page de la file relit la place de l'acheteur d'autant moins souvent que son attente est longue (entre 2 et 30 s), pour limiter les requêtes au pic (Q4). L'écran de réservation récupère le jeton d'admission avec `consulterPlace(spectacleId)` de `src/api/fileAttente.js` : la file le renvoie tant qu'il est valable (10 min), rien n'est gardé dans le navigateur (ADR 0012).

Le tableau de bord lit le flux SSE de l'analytique avec `lireFlux` (`src/api/flux.js`) : `EventSource` ne peut pas envoyer l'en-tête `Authorization`, la réponse de `fetch` est donc lue au fil de l'eau. L'analytique ferme le flux à l'expiration du jeton ; l'écran le rouvre avec un jeton renouvelé, et réessaie toutes les 3 s si l'analytique ou la passerelle ne répond pas.

## Ajouter un écran

1. Créer le composant dans `src/pages/`.
2. Ajouter sa route dans `src/App.jsx`, enveloppée dans `<ExigeRole>` si l'écran demande un rôle.
3. Appeler l'API avec `appelerApi` ; pour réserver, passer `jetonAdmission`, qui part dans l'en-tête `Jeton-Admission`.

`appelerApi` lève une `ErreurApi` (statut et message à afficher). Sur un 401, il renvoie vers la connexion.

## Tests

`npm test` lance les tests de `appelerApi`, de la recherche du catalogue, des calculs de la file d'attente et de la lecture du flux SSE (Vitest). Ils tournent aussi dans la construction de l'image et en CI.
