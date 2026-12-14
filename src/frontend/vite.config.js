import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// En développement, Vite renvoie /api/** vers la passerelle : le navigateur ne voit qu'une seule origine,
// celle de l'application, et la passerelle n'a pas besoin d'ouvrir CORS (ADR 0012).
// Dans le conteneur, c'est nginx qui joue ce rôle (nginx.conf).
const passerelle = process.env.TICKETRUSH_PASSERELLE_URL || 'http://localhost:8080';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // Le client Keycloak « ticketrush-web » n'accepte que http://localhost:5173 comme adresse de retour.
    strictPort: true,
    proxy: { '/api': { target: passerelle } },
  },
  test: { environment: 'node' },
});
