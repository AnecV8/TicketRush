import { appelerApi } from './client.js';

// API publique du catalogue : pas besoin d'être connecté.

// Adresse de la recherche : seuls les critères remplis partent dans la requête.
export function cheminRecherche({ date, lieu, artiste } = {}) {
  const criteres = new URLSearchParams();
  if (date) criteres.set('date', date);
  if (lieu?.trim()) criteres.set('lieu', lieu.trim());
  if (artiste?.trim()) criteres.set('artiste', artiste.trim());
  const texte = criteres.toString();
  return texte ? `/api/catalogue/spectacles?${texte}` : '/api/catalogue/spectacles';
}

export function rechercherSpectacles(criteres) {
  return appelerApi(cheminRecherche(criteres));
}

export function lireSpectacle(spectacleId) {
  return appelerApi(`/api/catalogue/spectacles/${spectacleId}`);
}

// Les prix sont en centimes dans l'API.
export function formaterPrix(centimes, devise = 'EUR') {
  return new Intl.NumberFormat('fr-FR', { style: 'currency', currency: devise }).format(centimes / 100);
}

export function formaterDate(instant) {
  return new Date(instant).toLocaleString('fr-FR', { dateStyle: 'full', timeStyle: 'short' });
}
