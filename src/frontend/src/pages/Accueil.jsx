import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { formaterDate, rechercherSpectacles } from '../api/catalogue.js';

// Spectacles à venir, avec la recherche par date, lieu et artiste (catalogue, lecture publique).
// Les critères sont dans l'adresse de la page (?lieu=paris) : on peut la partager ou revenir en arrière.
export default function Accueil() {
  const [criteresUrl, setCriteresUrl] = useSearchParams();
  const cle = criteresUrl.toString();
  const criteres = Object.fromEntries(criteresUrl);
  const [spectacles, setSpectacles] = useState(null);
  const [erreur, setErreur] = useState(null);

  useEffect(() => {
    let actif = true; // ignore la réponse d'une recherche remplacée par une plus récente
    setSpectacles(null);
    setErreur(null);
    rechercherSpectacles(Object.fromEntries(new URLSearchParams(cle)))
      .then((liste) => actif && setSpectacles(liste))
      .catch((e) => actif && setErreur(e.message));
    return () => {
      actif = false;
    };
  }, [cle]);

  function rechercher(evenement) {
    evenement.preventDefault();
    const formulaire = new FormData(evenement.target);
    const nouveaux = {};
    for (const champ of ['date', 'lieu', 'artiste']) {
      const valeur = formulaire.get(champ)?.trim();
      if (valeur) nouveaux[champ] = valeur;
    }
    setCriteresUrl(nouveaux);
  }

  const rechercheActive = Boolean(criteres.date || criteres.lieu || criteres.artiste);

  return (
    <>
      <h1>Spectacles à venir</h1>

      {/* key : le formulaire reprend les critères de l'adresse (bouton « Tout afficher », retour en arrière). */}
      <form className="recherche" onSubmit={rechercher} key={cle}>
        <label>
          Date <input type="date" name="date" defaultValue={criteres.date ?? ''} />
        </label>
        <label>
          Lieu <input name="lieu" placeholder="ville ou salle" defaultValue={criteres.lieu ?? ''} />
        </label>
        <label>
          Artiste <input name="artiste" defaultValue={criteres.artiste ?? ''} />
        </label>
        <button type="submit">Rechercher</button>
        {rechercheActive && (
          <button type="button" onClick={() => setCriteresUrl({})}>
            Tout afficher
          </button>
        )}
      </form>

      {erreur && <p className="erreur">{erreur}</p>}
      {!erreur && spectacles === null && <p>Chargement…</p>}
      {spectacles?.length === 0 && (
        <p>{rechercheActive ? 'Aucun spectacle ne correspond à la recherche.' : 'Aucun spectacle programmé.'}</p>
      )}
      <ul className="spectacles">
        {spectacles?.map((s) => (
          <li key={s.id}>
            <Link to={`/spectacles/${s.id}`}>
              <strong>{s.titre}</strong>
            </Link>
            {s.artiste && <> — {s.artiste}</>}
            <br />
            {s.salle ? `${s.salle}, ${s.lieu}` : s.lieu} — {formaterDate(s.debut)}
          </li>
        ))}
      </ul>
    </>
  );
}
