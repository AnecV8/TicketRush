import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { appelerApi } from '../api/client.js';

// Point d'entrée de l'organisateur : il choisit le spectacle dont il veut suivre la vente.
// Le catalogue ne dit pas qui organise quel spectacle : l'analytique refuse (404) le tableau d'un spectacle
// qui n'est pas le sien.
export default function MesVentes() {
  const [spectacles, setSpectacles] = useState(null);
  const [erreur, setErreur] = useState(null);

  useEffect(() => {
    appelerApi('/api/catalogue/spectacles').then(setSpectacles).catch((e) => setErreur(e.message));
  }, []);

  return (
    <>
      <h1>Suivre une vente</h1>
      <p>Choisissez l'un de vos spectacles pour voir ses ventes et sa file d'attente en direct.</p>
      {erreur && <p className="erreur">{erreur}</p>}
      {!erreur && spectacles === null && <p>Chargement…</p>}
      {spectacles?.length === 0 && <p>Aucun spectacle programmé.</p>}
      <ul>
        {spectacles?.map((s) => (
          <li key={s.id}>
            <Link to={`/organisateur/spectacles/${s.id}`}>{s.titre}</Link> — {s.lieu}, vente le{' '}
            {new Date(s.ouvertureVente).toLocaleString('fr-FR')}
          </li>
        ))}
      </ul>
    </>
  );
}
