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

Comptes de test du realm : `acheteur1` et `organisateur1`, mot de passe identique au nom (dette D12).

## Ce que fournit la base

| Fichier                  | Rôle                                                                                                          |
|--------------------------|---------------------------------------------------------------------------------------------------------------|
| `src/auth/keycloak.js`   | Connexion avec le client `ticketrush-web` (code d'autorisation + PKCE) ; jetons en mémoire                    |
| `src/auth/Session.jsx`   | `useSession()` : connecté ou non, nom, rôles, `seConnecter()`, `seDeconnecter()`                              |
| `src/auth/ExigeRole.jsx` | `<ExigeRole role="organisateur">` : écran réservé à un rôle (affichage seulement, la passerelle revérifie)    |
| `src/api/client.js`      | `appelerApi(chemin, { methode, corps, jetonAdmission })` : jeton renouvelé et ajouté, erreurs 401, 403 et 502 |
| `src/App.jsx`            | En-tête et routes : chaque écran y ajoute la sienne                                                           |

## Ajouter un écran

1. Créer le composant dans `src/pages/`.
2. Ajouter sa route dans `src/App.jsx`, enveloppée dans `<ExigeRole>` si l'écran demande un rôle.
3. Appeler l'API avec `appelerApi` ; pour réserver, passer `jetonAdmission`, qui part dans l'en-tête `Jeton-Admission`.

`appelerApi` lève une `ErreurApi` (statut et message à afficher). Sur un 401, il renvoie vers la connexion.

## Tests

`npm test` lance les tests de `appelerApi` (Vitest). Ils tournent aussi dans la construction de l'image et en CI.
