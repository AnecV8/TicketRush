import { describe, expect, it, vi } from 'vitest';
import { basculer, chrono, messageErreur, parCategorie, PLACES_MAX, secondesRestantes, total } from './reservation.js';

vi.mock('../auth/keycloak.js', () => ({ keycloak: {} }));

const plan = [
  { placeId: 'a', categorie: 'Fosse', prixCentimes: 4500, libre: true },
  { placeId: 'b', categorie: 'Balcon', prixCentimes: 3000, libre: false },
  { placeId: 'c', categorie: 'Fosse', prixCentimes: 4500, libre: true },
];

describe('basculer', () => {
  it('ajoute puis retire une place', () => {
    expect(basculer([], 'a')).toEqual(['a']);
    expect(basculer(['a', 'c'], 'a')).toEqual(['c']);
  });

  it(`refuse une place de plus que ${PLACES_MAX}`, () => {
    expect(basculer(['1', '2', '3', '4'], '5')).toEqual(['1', '2', '3', '4']);
  });
});

describe('parCategorie', () => {
  it('regroupe par catégorie dans l\'ordre et numérote chaque catégorie', () => {
    const groupes = parCategorie(plan);
    expect(groupes.map((g) => g.categorie)).toEqual(['Fosse', 'Balcon']);
    expect(groupes[0].places.map((p) => [p.placeId, p.numero])).toEqual([['a', 1], ['c', 2]]);
  });
});

describe('total', () => {
  it('additionne le prix des places choisies', () => {
    expect(total(plan, ['a', 'b'])).toBe(7500);
    expect(total(plan, [])).toBe(0);
  });
});

describe('secondesRestantes et chrono', () => {
  it('compte à rebours jusqu\'à la fin du blocage, sans passer sous zéro', () => {
    const maintenant = Date.parse('2026-12-16T10:00:00Z');
    expect(secondesRestantes('2026-12-16T10:05:00Z', maintenant)).toBe(300);
    expect(secondesRestantes('2026-12-16T09:59:00Z', maintenant)).toBe(0);
    expect(chrono(300)).toBe('5:00');
    expect(chrono(65)).toBe('1:05');
  });
});

describe('messageErreur', () => {
  it('explique chaque refus de la réservation', () => {
    expect(messageErreur({ statut: 409 })).toMatch(/rien n'a été bloqué/);
    expect(messageErreur({ statut: 402 })).toMatch(/remises en vente/);
    expect(messageErreur({ statut: 503 })).toMatch(/restent bloquées/);
    expect(messageErreur({ statut: 500, message: 'Erreur 500.' })).toBe('Erreur 500.');
  });
});
