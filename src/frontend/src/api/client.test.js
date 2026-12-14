import { describe, expect, it, vi } from 'vitest';
import { creerClientApi, ErreurApi } from './client.js';

vi.mock('../auth/keycloak.js', () => ({ keycloak: {} }));

function faussesReponses(statut, corps, type = 'application/json') {
  return vi.fn(async () => ({
    status: statut,
    ok: statut >= 200 && statut < 300,
    headers: { get: () => type },
    json: async () => corps,
    text: async () => String(corps),
  }));
}

function connecte() {
  return { authenticated: true, token: 'jeton-acces', updateToken: vi.fn(async () => true), login: vi.fn() };
}

describe('appelerApi', () => {
  it('renouvelle le jeton puis l\'envoie à la passerelle', async () => {
    const kc = connecte();
    const envoyer = faussesReponses(200, { position: 3 });
    const reponse = await creerClientApi(kc, envoyer)('/api/file-attente/ventes/1/position');

    expect(reponse).toEqual({ position: 3 });
    expect(kc.updateToken).toHaveBeenCalledWith(30);
    expect(envoyer.mock.calls[0][1].headers.Authorization).toBe('Bearer jeton-acces');
  });

  it('n\'envoie aucun jeton pour un visiteur anonyme (catalogue public)', async () => {
    const envoyer = faussesReponses(200, []);
    await creerClientApi({ authenticated: false }, envoyer)('/api/catalogue/spectacles');

    expect(envoyer.mock.calls[0][1].headers.Authorization).toBeUndefined();
  });

  it('ajoute le jeton d\'admission et le corps JSON pour réserver', async () => {
    const envoyer = faussesReponses(201, { id: 'r1' });
    await creerClientApi(connecte(), envoyer)('/api/reservations', {
      methode: 'POST', corps: { placeId: 'p1' }, jetonAdmission: 'jeton-admission',
    });

    const requete = envoyer.mock.calls[0][1];
    expect(requete.method).toBe('POST');
    expect(requete.headers['Jeton-Admission']).toBe('jeton-admission');
    expect(requete.body).toBe('{"placeId":"p1"}');
  });

  it('ajoute la clé d\'idempotence si on la donne, et seulement dans ce cas', async () => {
    const envoyer = faussesReponses(201, { id: 'r1' });
    const appelerApi = creerClientApi(connecte(), envoyer);
    await appelerApi('/api/reservations', { methode: 'POST', corps: {}, cleIdempotence: 'cle-1' });
    await appelerApi('/api/reservations/r1');

    expect(envoyer.mock.calls[0][1].headers['Idempotency-Key']).toBe('cle-1');
    expect(envoyer.mock.calls[1][1].headers['Idempotency-Key']).toBeUndefined();
  });

  it('renvoie vers la connexion sur un 401', async () => {
    const kc = connecte();
    const appel = creerClientApi(kc, faussesReponses(401, null))('/api/file-attente/ventes/1/entree', { methode: 'POST' });

    await expect(appel).rejects.toMatchObject({ statut: 401 });
    expect(kc.login).toHaveBeenCalled();
  });

  it('renvoie vers la connexion si le jeton ne peut plus être renouvelé', async () => {
    const kc = { ...connecte(), updateToken: vi.fn(async () => { throw new Error('session expirée'); }) };
    const envoyer = faussesReponses(200, {});

    await expect(creerClientApi(kc, envoyer)('/api/reservations')).rejects.toBeInstanceOf(ErreurApi);
    expect(kc.login).toHaveBeenCalled();
    expect(envoyer).not.toHaveBeenCalled();
  });

  it('affiche le message de la passerelle quand un service est arrêté (502)', async () => {
    const appel = creerClientApi({ authenticated: false }, faussesReponses(502, { title: 'Service indisponible' }))('/api/catalogue/spectacles');

    await expect(appel).rejects.toMatchObject({ statut: 502, message: 'Service indisponible' });
  });

  it('donne un message par défaut sans corps JSON (403 sans détail)', async () => {
    const envoyer = vi.fn(async () => ({ status: 403, ok: false, headers: { get: () => '' }, json: async () => { throw new Error(); } }));

    await expect(creerClientApi(connecte(), envoyer)('/api/reservations')).rejects.toMatchObject({ statut: 403, message: 'Accès refusé.' });
  });
});
