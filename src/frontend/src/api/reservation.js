import { appelerApi } from './client.js';

// API de la réservation (ADR 0013, ADR 0014). Le compte est celui du jeton d'accès ; réserver et payer demandent
// aussi le jeton d'admission, relu dans la file d'attente (consulterPlace) et jamais gardé dans le navigateur.
export const PLACES_MAX = 4;

// Plan de salle : [{ placeId, categorie, prixCentimes, libre }].
export function consulterPlaces(spectacleId) {
  return appelerApi(`/api/reservations/ventes/${spectacleId}/places`);
}

// Bloque les places pour 5 min, tout ou rien : 201, ou 409 si l'une est déjà prise (rien n'est bloqué).
// La clé d'idempotence évite une seconde réservation si l'acheteur clique deux fois ou si la réponse se perd.
export function reserver(spectacleId, placeIds, jetonAdmission, cleIdempotence) {
  return appelerApi('/api/reservations', {
    methode: 'POST',
    corps: { spectacleId, placeIds },
    jetonAdmission,
    cleIdempotence,
  });
}

// Paie : 200 si confirmée, 402 si refusée (places libérées), 503 si le prestataire ne répond pas (places gardées).
// Réessayer ne débite jamais deux fois : la réservation sert de clé d'idempotence chez le prestataire.
export function payer(reservationId, jetonAdmission) {
  return appelerApi(`/api/reservations/${reservationId}/paiement`, { methode: 'POST', jetonAdmission });
}

export function consulterReservation(reservationId) {
  return appelerApi(`/api/reservations/${reservationId}`);
}

// Ajoute ou retire une place de la sélection, sans dépasser PLACES_MAX.
export function basculer(selection, placeId) {
  if (selection.includes(placeId)) {
    return selection.filter((id) => id !== placeId);
  }
  return selection.length >= PLACES_MAX ? selection : [...selection, placeId];
}

// Regroupe le plan par catégorie, dans l'ordre d'arrivée, et numérote les places de chaque catégorie.
export function parCategorie(places) {
  const groupes = new Map();
  for (const place of places) {
    const groupe = groupes.get(place.categorie) ?? { categorie: place.categorie, prixCentimes: place.prixCentimes, places: [] };
    groupe.places.push({ ...place, numero: groupe.places.length + 1 });
    groupes.set(place.categorie, groupe);
  }
  return [...groupes.values()];
}

export function total(places, selection) {
  return places.filter((p) => selection.includes(p.placeId)).reduce((somme, p) => somme + p.prixCentimes, 0);
}

export function prix(centimes, devise = 'EUR') {
  return new Intl.NumberFormat('fr-FR', { style: 'currency', currency: devise }).format(centimes / 100);
}

// Secondes restantes avant la fin du blocage (expireLe au format ISO 8601), jamais négatives.
export function secondesRestantes(expireLe, maintenant = Date.now()) {
  return Math.max(0, Math.floor((Date.parse(expireLe) - maintenant) / 1000));
}

export function chrono(secondes) {
  return `${Math.floor(secondes / 60)}:${String(secondes % 60).padStart(2, '0')}`;
}

// Ce qu'on dit à l'acheteur selon le code de la réservation.
export function messageErreur(erreur) {
  switch (erreur?.statut) {
    case 409:
      return "Une des places vient d'être prise par quelqu'un d'autre : rien n'a été bloqué, choisissez-en d'autres.";
    case 402:
      return 'Paiement refusé : vos places ont été remises en vente.';
    case 503:
      return 'Le service de paiement ne répond pas. Vos places restent bloquées : réessayez dans un instant.';
    case 403:
      return "Votre passage n'est plus valable : repassez par la file d'attente.";
    default:
      return erreur?.message ?? 'Erreur inattendue.';
  }
}
