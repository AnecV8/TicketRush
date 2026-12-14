import { describe, expect, it, vi } from 'vitest';
import { ErreurApi } from './client.js';
import { creerLecteurFlux, decouperEvenements } from './flux.js';

vi.mock('../auth/keycloak.js', () => ({ keycloak: {} }));

function connecte() {
  return { authenticated: true, token: 'jeton-acces', updateToken: vi.fn(async () => true), login: vi.fn() };
}

// Réponse dont le corps arrive en plusieurs morceaux, comme sur le réseau.
function fluxEnMorceaux(...morceaux) {
  const encodeur = new TextEncoder();
  return vi.fn(async () => ({
    status: 200,
    ok: true,
    body: new ReadableStream({
      start(controleur) {
        morceaux.forEach((m) => controleur.enqueue(encodeur.encode(m)));
        controleur.close();
      },
    }),
  }));
}

describe('decouperEvenements', () => {
  it('lit le nom et les données d\'un événement de Spring (sans espace après les deux-points)', () => {
    const { evenements, reste } = decouperEvenements('event:tableau\ndata:{"places":3}\n\n');
    expect(evenements).toEqual([{ nom: 'tableau', donnees: '{"places":3}' }]);
    expect(reste).toBe('');
  });

  it('garde un événement incomplet pour la suite, et accepte \\r\\n et les commentaires', () => {
    const { evenements, reste } = decouperEvenements(': ping\r\n\r\nevent: tableau\r\ndata: a\r\ndata: b\r\n\r\nevent:tab');
    expect(evenements).toEqual([{ nom: 'tableau', donnees: 'a\nb' }]);
    expect(reste).toBe('event:tab');
  });
});

describe('lireFlux', () => {
  it('envoie le jeton renouvelé et rend chaque événement, même coupé entre deux morceaux', async () => {
    const kc = connecte();
    const envoyer = fluxEnMorceaux('event:tableau\nda', 'ta:{"places":1}\n\nevent:tableau\ndata:{"places":2}\n\n');
    const recus = [];
    await creerLecteurFlux(kc, envoyer)('/api/analytique/spectacles/1/flux', {
      surEvenement: (nom, donnees) => recus.push([nom, JSON.parse(donnees).places]),
    });

    expect(kc.updateToken).toHaveBeenCalledWith(30);
    expect(envoyer.mock.calls[0][1].headers.Authorization).toBe('Bearer jeton-acces');
    expect(envoyer.mock.calls[0][1].headers.Accept).toBe('text/event-stream');
    expect(recus).toEqual([['tableau', 1], ['tableau', 2]]);
  });

  it('lève une ErreurApi 404 quand le spectacle n\'est pas à cet organisateur', async () => {
    const envoyer = vi.fn(async () => ({ status: 404, ok: false }));
    const lecture = creerLecteurFlux(connecte(), envoyer)('/api/analytique/spectacles/1/flux', { surEvenement: vi.fn() });

    await expect(lecture).rejects.toEqual(new ErreurApi(404, 'Ce spectacle n\'existe pas, ou vous n\'en êtes pas l\'organisateur.'));
  });

  it('renvoie vers la connexion sur un 401', async () => {
    const kc = connecte();
    const envoyer = vi.fn(async () => ({ status: 401, ok: false }));
    await expect(creerLecteurFlux(kc, envoyer)('/x', { surEvenement: vi.fn() })).rejects.toBeInstanceOf(ErreurApi);
    expect(kc.login).toHaveBeenCalled();
  });
});
