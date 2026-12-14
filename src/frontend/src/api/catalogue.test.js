import { describe, expect, it, vi } from 'vitest';
import { cheminRecherche, formaterPrix } from './catalogue.js';

vi.mock('../auth/keycloak.js', () => ({ keycloak: {} }));

describe('cheminRecherche', () => {
  it('sans critère, renvoie la liste des spectacles à venir', () => {
    expect(cheminRecherche()).toBe('/api/catalogue/spectacles');
    expect(cheminRecherche({ date: '', lieu: '  ', artiste: '' })).toBe('/api/catalogue/spectacles');
  });

  it('n\'envoie que les critères remplis, encodés', () => {
    expect(cheminRecherche({ date: '2026-12-20', lieu: ' Zénith ', artiste: '' }))
      .toBe('/api/catalogue/spectacles?date=2026-12-20&lieu=Z%C3%A9nith');
    expect(cheminRecherche({ artiste: 'Orchestre de Paris' }))
      .toBe('/api/catalogue/spectacles?artiste=Orchestre+de+Paris');
  });
});

describe('formaterPrix', () => {
  it('convertit les centimes en euros', () => {
    expect(formaterPrix(4500, 'EUR').replace(/\s/g, ' ')).toBe('45,00 €');
  });
});
