import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { formaterDate, formaterPrix, lireSpectacle } from '../api/catalogue.js';

// Fiche d'un spectacle (catalogue, lecture publique) : informations, plan de salle et accès à la file d'attente.
export default function FicheSpectacle() {
  const { spectacleId } = useParams();
  const [spectacle, setSpectacle] = useState(null);
  const [erreur, setErreur] = useState(null);

  useEffect(() => {
    lireSpectacle(spectacleId).then(setSpectacle).catch((e) => setErreur(e.message));
  }, [spectacleId]);

  if (erreur) {
    return (
      <>
        <p className="erreur">{erreur}</p>
        <Link to="/">← Spectacles à venir</Link>
      </>
    );
  }
  if (!spectacle) {
    return <p>Chargement…</p>;
  }

  const totalPlaces = spectacle.categories.reduce((total, c) => total + c.nombrePlaces, 0);

  return (
    <>
      <p>
        <Link to="/">← Spectacles à venir</Link>
      </p>
      <h1>{spectacle.titre}</h1>
      {spectacle.artiste && <p className="artiste">{spectacle.artiste}</p>}
      <p>
        {spectacle.salle ? `${spectacle.salle}, ${spectacle.lieu}` : spectacle.lieu}
        <br />
        {formaterDate(spectacle.debut)}
      </p>

      <h2>Plan de salle</h2>
      <table>
        <thead>
          <tr><th>Catégorie</th><th>Prix</th><th>Places</th></tr>
        </thead>
        <tbody>
          {spectacle.categories.map((c) => (
            <tr key={c.nom}>
              <td>{c.nom}</td>
              <td>{formaterPrix(c.prixCentimes, spectacle.devise)}</td>
              <td>{c.nombrePlaces}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr><th>Total</th><th></th><th>{totalPlaces}</th></tr>
        </tfoot>
      </table>
      <p>Les places encore libres s'affichent à la réservation, une fois admis par la file d'attente.</p>

      <h2>Mise en vente</h2>
      <p>Ouverture de la vente : {formaterDate(spectacle.ouvertureVente)}. La salle d'attente ouvre 15 minutes avant.</p>
      <Link className="bouton" to={`/ventes/${spectacle.id}/file`} state={{ titre: spectacle.titre }}>
        Entrer dans la file d'attente
      </Link>
    </>
  );
}
