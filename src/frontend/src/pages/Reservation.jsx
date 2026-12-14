import { useCallback, useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { consulterPlace } from '../api/fileAttente.js';
import {
  basculer, chrono, consulterPlaces, consulterReservation, messageErreur, parCategorie, payer, PLACES_MAX, prix, reserver,
  secondesRestantes, total,
} from '../api/reservation.js';

// Écran de réservation d'une vente (ADR 0013, ADR 0014) : choisir 1 à 4 places, les bloquer 5 min, puis payer.
// La réservation en cours est dans l'adresse (?reservation=…) : un rechargement de la page la retrouve.
export default function Reservation() {
  const { spectacleId } = useParams();
  const [parametres, setParametres] = useSearchParams();
  const reservationId = parametres.get('reservation');

  const [jeton, setJeton] = useState(undefined); // undefined : chargement ; null : pas admis
  const [places, setPlaces] = useState([]);
  const [selection, setSelection] = useState([]);
  const [cle, setCle] = useState(() => crypto.randomUUID());
  const [reservation, setReservation] = useState(null);
  const [enCours, setEnCours] = useState(false);
  const [erreur, setErreur] = useState(null);
  const [restant, setRestant] = useState(0);

  // Le jeton d'admission est relu dans la file d'attente, jamais gardé dans le navigateur (ADR 0012).
  useEffect(() => {
    consulterPlace(spectacleId)
      .then((place) => setJeton(place?.jetonAdmission ?? null))
      .catch(() => setJeton(null));
  }, [spectacleId]);

  const chargerPlaces = useCallback(async () => {
    try {
      setPlaces(await consulterPlaces(spectacleId));
    } catch (e) {
      setErreur(e.message);
    }
  }, [spectacleId]);

  useEffect(() => {
    chargerPlaces();
  }, [chargerPlaces]);

  useEffect(() => {
    if (!reservationId) {
      setReservation(null);
      return;
    }
    consulterReservation(reservationId).then(setReservation).catch((e) => setErreur(e.message));
  }, [reservationId]);

  // Compte à rebours du blocage de 5 min.
  useEffect(() => {
    if (reservation?.statut !== 'BLOQUEE') {
      return undefined;
    }
    const mettreAJour = () => setRestant(secondesRestantes(reservation.expireLe));
    mettreAJour();
    const minuterie = setInterval(mettreAJour, 1000);
    return () => clearInterval(minuterie);
  }, [reservation]);

  // Une nouvelle sélection est une nouvelle demande : elle reçoit une nouvelle clé d'idempotence.
  function choisir(placeId) {
    setSelection((actuelle) => basculer(actuelle, placeId));
    setCle(crypto.randomUUID());
    setErreur(null);
  }

  async function bloquer() {
    setEnCours(true);
    try {
      const nouvelle = await reserver(spectacleId, selection, jeton, cle);
      setReservation(nouvelle);
      setParametres({ reservation: nouvelle.id });
      setErreur(null);
    } catch (e) {
      setErreur(messageErreur(e));
      if (e.statut === 409) {
        setSelection([]);
        await chargerPlaces();
      }
    } finally {
      setEnCours(false);
    }
  }

  async function regler() {
    setEnCours(true);
    try {
      setReservation(await payer(reservation.id, jeton));
      setErreur(null);
    } catch (e) {
      // 409 ici : un autre passage (l'expiration) touchait la réservation au même moment.
      setErreur(e.statut === 409 ? e.message : messageErreur(e));
      if (e.statut === 402) {
        recommencer();
      } else {
        consulterReservation(reservation.id).then(setReservation).catch(() => {});
      }
    } finally {
      setEnCours(false);
    }
  }

  function recommencer() {
    setParametres({});
    setSelection([]);
    setCle(crypto.randomUUID());
    chargerPlaces();
  }

  if (jeton === undefined) {
    return <p>Chargement…</p>;
  }

  if (jeton === null && reservation?.statut !== 'CONFIRMEE') {
    return (
      <>
        <h1>Réservation</h1>
        <p>Pour réserver, il faut d'abord être admis par la file d'attente.</p>
        <Link to={`/ventes/${spectacleId}/file`} className="bouton">Aller à la file d'attente</Link>
      </>
    );
  }

  if (reservation?.statut === 'CONFIRMEE') {
    return (
      <>
        <h1>C'est réservé !</h1>
        <p>
          {reservation.places.length} billet(s) pour {prix(reservation.montantTotalCentimes, reservation.devise)}.
        </p>
        <ul>
          {reservation.places.map((p) => (
            <li key={p.placeId}>{p.categorie} : {prix(p.prixCentimes, reservation.devise)}</li>
          ))}
        </ul>
        <p>Référence : <code>{reservation.id}</code></p>
      </>
    );
  }

  if (reservation && ['BLOQUEE', 'PAIEMENT_EN_COURS'].includes(reservation.statut)) {
    return (
      <>
        <h1>Paiement</h1>
        {erreur && <p className="erreur">{erreur}</p>}
        <p>
          {reservation.places.length} place(s) bloquée(s) pour vous :{' '}
          <strong>{prix(reservation.montantTotalCentimes, reservation.devise)}</strong>
        </p>
        {reservation.statut === 'BLOQUEE' && (
          <p className="position">Temps restant pour payer : <strong>{chrono(restant)}</strong></p>
        )}
        {reservation.statut === 'PAIEMENT_EN_COURS' && <p>Paiement en cours de vérification…</p>}
        <button onClick={regler} disabled={enCours || restant === 0}>
          {enCours ? 'Paiement…' : 'Payer'}
        </button>
        {restant === 0 && reservation.statut === 'BLOQUEE' && (
          <p>
            Le temps est écoulé : vos places vont être remises en vente.{' '}
            <button onClick={recommencer}>Choisir à nouveau</button>
          </p>
        )}
      </>
    );
  }

  return (
    <>
      <h1>Choisissez vos places</h1>
      {reservation && (
        <p className="erreur">
          Votre réservation précédente est {reservation.statut === 'EXPIREE' ? 'expirée' : 'annulée'} : choisissez à nouveau.
        </p>
      )}
      {erreur && <p className="erreur">{erreur}</p>}
      <p>Jusqu'à {PLACES_MAX} places. Elles seront bloquées pour vous pendant 5 minutes, le temps de payer.</p>

      {parCategorie(places).map((groupe) => (
        <section key={groupe.categorie}>
          <h2>{groupe.categorie} : {prix(groupe.prixCentimes)}</h2>
          <div className="plan">
            {groupe.places.map((p) => (
              <button
                key={p.placeId}
                className={selection.includes(p.placeId) ? 'siege choisi' : 'siege'}
                disabled={!p.libre}
                aria-pressed={selection.includes(p.placeId)}
                title={p.libre ? `Place ${p.numero}` : `Place ${p.numero}, déjà prise`}
                onClick={() => choisir(p.placeId)}
              >
                {p.numero}
              </button>
            ))}
          </div>
        </section>
      ))}
      {places.length === 0 && !erreur && <p>Aucune place pour cette vente.</p>}

      <p>
        {selection.length} place(s) choisie(s) : <strong>{prix(total(places, selection))}</strong>
      </p>
      <button className="bouton" onClick={bloquer} disabled={enCours || selection.length === 0}>
        {enCours ? 'Réservation…' : 'Réserver'}
      </button>
    </>
  );
}
