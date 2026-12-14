import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { appelerApi } from '../api/client.js';

// Point d'entrée de l'organisateur : il choisit le spectacle dont il veut suivre la vente.
// L'analytique ne renvoie que les spectacles du compte connecté (GET /api/analytique/spectacles). Le catalogue
// complète avec la date d'ouverture de la vente, tant que le spectacle est à venir.
export default function MesVentes() {
  const [spectacles, setSpectacles] = useState(null);
  const [erreur, setErreur] = useState(null);

  useEffect(() => {
    Promise.all([
      appelerApi('/api/analytique/spectacles'),
      appelerApi('/api/catalogue/spectacles').catch(() => []), // détail facultatif : la liste reste utilisable
    ])
      .then(([miens, catalogue]) => {
        const details = new Map(catalogue.map((s) => [s.id, s]));
        setSpectacles(miens.map((s) => ({ ...s, detail: details.get(s.spectacleId) })));
      })
      .catch((e) => setErreur(e.message));
  }, []);

  return (
    <>
      <h1>Mes ventes</h1>
      <p>Choisissez l'un de vos spectacles pour voir ses ventes et sa file d'attente en direct.</p>
      {erreur && <p className="erreur">{erreur}</p>}
      {!erreur && spectacles === null && <p>Chargement…</p>}
      {spectacles?.length === 0 && <p>Vous n'avez encore programmé aucun spectacle.</p>}
      <ul>
        {spectacles?.map((s) => (
          <li key={s.spectacleId}>
            <Link to={`/organisateur/spectacles/${s.spectacleId}`}>{s.titre}</Link>
            {s.detail && ` — ${s.detail.lieu}, vente le ${new Date(s.detail.ouvertureVente).toLocaleString('fr-FR')}`}
          </li>
        ))}
      </ul>
    </>
  );
}
