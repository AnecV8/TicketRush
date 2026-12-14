import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useParams } from 'react-router';
import { consulterPlace, delaiAvantConsultation, entrerDansLaFile, texteAttente } from '../api/fileAttente.js';

// Écran de la file d'attente d'une vente (ADR 0010) : entrer, voir sa position et son attente, puis réserver.
export default function FileAttente() {
  const { spectacleId } = useParams();
  const titre = useLocation().state?.titre; // donné par le lien de l'accueil, pour éviter un appel au catalogue
  const [place, setPlace] = useState(undefined); // undefined : chargement ; null : pas dans la file
  const [erreur, setErreur] = useState(null);
  const [consultations, setConsultations] = useState(0);

  // Après un rechargement de la page, la file a gardé la place : on la relit, sans entrer à nouveau.
  const consulter = useCallback(async () => {
    try {
      setPlace(await consulterPlace(spectacleId));
      setErreur(null);
    } catch (e) {
      if (e.statut === 404) {
        setPlace(null);
      } else {
        setErreur(e.message); // 502 par exemple : on réessaie à la prochaine consultation
      }
    } finally {
      setConsultations((n) => n + 1);
    }
  }, [spectacleId]);

  useEffect(() => {
    consulter();
  }, [consulter]);

  // Tant que l'acheteur n'est pas admis, on relit sa place après un délai qui dépend de son attente.
  useEffect(() => {
    if (place === null || place?.jetonAdmission) {
      return undefined;
    }
    const minuterie = setTimeout(consulter, delaiAvantConsultation(place));
    return () => clearTimeout(minuterie);
  }, [place, consultations, consulter]);

  async function entrer() {
    try {
      setPlace(await entrerDansLaFile(spectacleId));
      setErreur(null);
    } catch (e) {
      setErreur(e.message); // 409 : la salle d'attente n'est pas encore ouverte ; 404 : vente inconnue
    }
  }

  return (
    <>
      <h1>File d'attente{titre && ` : ${titre}`}</h1>
      {erreur && <p className="erreur">{erreur}</p>}
      {place === undefined && !erreur && <p>Chargement…</p>}

      {place === null && (
        <>
          <p>Vous n'êtes pas encore dans la file de cette vente.</p>
          <button onClick={entrer}>Entrer dans la file</button>
        </>
      )}

      {place?.jetonAdmission && (
        <>
          <h2>C'est votre tour !</h2>
          <p>Vous avez 10 minutes pour réserver vos places.</p>
          <Link to={`/ventes/${spectacleId}/reservation`}>Choisir mes places</Link>
        </>
      )}

      {place?.etape === 'SALLE_ATTENTE' && (
        <p>
          Vous êtes dans la salle d'attente. À l'ouverture de la vente, l'ordre de passage des personnes présentes
          sera tiré au sort : inutile d'arriver le premier.
        </p>
      )}

      {place?.etape === 'OUVERTE' && !place.jetonAdmission && (
        <>
          <p className="position">
            Position : <strong>{place.position}</strong>
          </p>
          <p>Attente estimée : {texteAttente(place.attenteEstimee)}</p>
        </>
      )}

      {place && !place.jetonAdmission && <p>Gardez cette page ouverte : elle se met à jour toute seule.</p>}
    </>
  );
}
