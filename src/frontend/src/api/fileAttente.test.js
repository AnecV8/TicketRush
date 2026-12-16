import { describe, expect, it, vi } from 'vitest';
import { attendSonTour, delaiAvantConsultation, enSecondes, texteAttente } from './fileAttente.js';

vi.mock('../auth/keycloak.js', () => ({ keycloak: {} }));

describe('enSecondes', () => {
  it('lit une durée ISO 8601 ou un nombre de secondes', () => {
    expect(enSecondes('PT40S')).toBe(40);
    expect(enSecondes('PT16M40S')).toBe(1000);
    expect(enSecondes('PT1H')).toBe(3600);
    expect(enSecondes(12)).toBe(12);
    expect(enSecondes(null)).toBeNull();
  });
});

describe('texteAttente', () => {
  it('arrondit à la minute supérieure', () => {
    expect(texteAttente('PT40S')).toBe("moins d'une minute");
    expect(texteAttente('PT61S')).toBe('environ 2 min');
  });
});

describe('attendSonTour', () => {
  it('relit la place pendant l\'attente seulement', () => {
    expect(attendSonTour(undefined)).toBe(true);
    expect(attendSonTour({ etape: 'SALLE_ATTENTE' })).toBe(true);
    expect(attendSonTour({ etape: 'OUVERTE', position: 3 })).toBe(true);
    expect(attendSonTour(null)).toBe(false);
    expect(attendSonTour({ etape: 'OUVERTE', jetonAdmission: 'jeton' })).toBe(false);
    expect(attendSonTour({ etape: 'FERMEE' })).toBe(false);
  });
});

describe('delaiAvantConsultation', () => {
  it('consulte moins souvent quand l\'attente est longue, entre 2 et 30 s', () => {
    expect(delaiAvantConsultation({ etape: 'OUVERTE', attenteEstimee: 'PT1S' })).toBe(2000);
    expect(delaiAvantConsultation({ etape: 'OUVERTE', attenteEstimee: 'PT40S' })).toBe(10_000);
    expect(delaiAvantConsultation({ etape: 'OUVERTE', attenteEstimee: 'PT16M40S' })).toBe(30_000);
  });

  it('consulte toutes les 10 s dans la salle d\'attente', () => {
    expect(delaiAvantConsultation({ etape: 'SALLE_ATTENTE', position: null })).toBe(10_000);
  });
});
