import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';
import { demarrerConnexion } from './auth/keycloak.js';
import { FournisseurSession } from './auth/Session.jsx';
import './index.css';

// Keycloak injoignable : l'application s'affiche quand même, sans connexion (le catalogue reste public).
demarrerConnexion()
  .catch((erreur) => console.error('Keycloak injoignable', erreur))
  .finally(() => {
    createRoot(document.getElementById('racine')).render(
      <StrictMode>
        <FournisseurSession>
          <App />
        </FournisseurSession>
      </StrictMode>,
    );
  });
