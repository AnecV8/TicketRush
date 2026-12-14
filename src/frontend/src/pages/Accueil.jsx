import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { appelerApi } from '../api/client.js';

// Vérifie de bout en bout l'appel à la passerelle (lecture publique du catalogue).
// Les vrais écrans du catalogue (recherche, fiche, places) viendront ensuite.
export default function Accueil() {
  const [spectacles, setSpectacles] = useState(null);
  const [erreur, setErreur] = useState(null);

  useEffect(() => {
    appelerApi('/api/catalogue/spectacles').then(setSpectacles).catch((e) => setErreur(e.message));
  }, []);

  return (
    <>
      <h1>Spectacles à venir</h1>
      {erreur && <p className="erreur">{erreur}</p>}
      {!erreur && spectacles === null && <p>Chargement…</p>}
      {spectacles?.length === 0 && <p>Aucun spectacle programmé.</p>}
      <ul>
        {spectacles?.map((s) => (
          <li key={s.id}>
            <strong>{s.titre}</strong> — {s.lieu}, le {new Date(s.debut).toLocaleString('fr-FR')}.
            {' '}Vente le {new Date(s.ouvertureVente).toLocaleString('fr-FR')} :{' '}
            <Link to={`/ventes/${s.id}/file`} state={{ titre: s.titre }}>file d'attente</Link>
          </li>
        ))}
      </ul>
    </>
  );
}
