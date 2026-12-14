import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { appelerApi, ErreurApi } from '../api/client.js';
import { lireFlux } from '../api/flux.js';

// Tableau de bord de l'organisateur (objectif O5, scénario Q6) : ventes et file d'attente d'un spectacle, en direct.
// L'analytique envoie un événement « tableau » à l'ouverture du flux, puis à chaque changement (ADR 0007).

const ATTENTE_RECONNEXION_MS = 3000;
const MINUTES_AFFICHEES = 10;

// Ouvre le flux, et le rouvre quand il se ferme : l'analytique le ferme à l'expiration du jeton d'accès,
// et lireFlux renouvelle le jeton avant chaque ouverture.
function useTableauEnDirect(spectacleId) {
  const [tableau, setTableau] = useState(null);
  const [etat, setEtat] = useState('connexion');
  const [erreur, setErreur] = useState(null);

  useEffect(() => {
    const arret = new AbortController();
    const attendre = (ms) => new Promise((fin) => setTimeout(fin, ms));

    (async () => {
      while (!arret.signal.aborted) {
        const ouverture = Date.now();
        try {
          await lireFlux(`/api/analytique/spectacles/${spectacleId}/flux`, {
            signal: arret.signal,
            surEvenement: (nom, donnees) => {
              if (nom !== 'tableau') return;
              setTableau(JSON.parse(donnees));
              setEtat('direct');
              setErreur(null);
            },
          });
          // Flux fermé par le serveur : on le rouvre, sans boucler si la fermeture est immédiate.
          if (Date.now() - ouverture < 1000) await attendre(ATTENTE_RECONNEXION_MS);
        } catch (e) {
          if (arret.signal.aborted) return;
          if (e instanceof ErreurApi && [401, 403, 404].includes(e.statut)) {
            setErreur(e.message);
            setEtat('arrete');
            return;
          }
          // Passerelle ou analytique indisponible (502), réseau coupé : on réessaie.
          setErreur(e.message);
          setEtat('reconnexion');
          await attendre(ATTENTE_RECONNEXION_MS);
        }
      }
    })();

    return () => arret.abort();
  }, [spectacleId]);

  return { tableau, etat, erreur };
}

function heure(minute) {
  return new Date(minute).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
}

// Ventes et file d'attente réunies par minute, la plus récente en premier.
function parMinute(tableau) {
  const minutes = new Map();
  const ligne = (minute) => {
    if (!minutes.has(minute)) minutes.set(minute, { minute, places: 0, montantCentimes: 0, entrees: 0, admis: 0 });
    return minutes.get(minute);
  };
  for (const m of tableau.parMinute) Object.assign(ligne(m.minute), { places: m.places, montantCentimes: m.montantCentimes });
  for (const m of tableau.file.parMinute) Object.assign(ligne(m.minute), { entrees: m.entrees, admis: m.admis });
  return [...minutes.values()].sort((a, b) => Date.parse(b.minute) - Date.parse(a.minute)).slice(0, MINUTES_AFFICHEES);
}

const LIBELLES_ETAT = {
  connexion: 'Connexion…',
  direct: 'En direct',
  reconnexion: 'Reconnexion…',
  arrete: 'Arrêté',
};

export default function TableauDeBord() {
  const { spectacleId: id } = useParams();
  const { tableau, etat, erreur } = useTableauEnDirect(id);
  const [devise, setDevise] = useState('EUR');

  useEffect(() => {
    appelerApi(`/api/catalogue/spectacles/${id}`).then((s) => s?.devise && setDevise(s.devise)).catch(() => {});
  }, [id]);

  const montant = (centimes) =>
    new Intl.NumberFormat('fr-FR', { style: 'currency', currency: devise }).format(centimes / 100);

  const minutes = tableau ? parMinute(tableau) : [];
  const maxPlaces = Math.max(1, ...minutes.map((m) => m.places));

  return (
    <>
      <p>
        <Link to="/organisateur">← Mes ventes</Link>
      </p>
      <h1>{tableau?.titre ?? 'Tableau de bord'}</h1>
      <p className={`etat etat-${etat}`}>{LIBELLES_ETAT[etat]}</p>
      {erreur && <p className="erreur">{erreur}</p>}

      {tableau && (
        <>
          <div className="chiffres">
            <div><span>{tableau.places}</span>places vendues</div>
            <div><span>{montant(tableau.montantCentimes)}</span>chiffre d'affaires</div>
            <div><span>{tableau.file.enAttente}</span>acheteurs en attente</div>
            <div><span>{tableau.file.admis}</span>acheteurs admis</div>
          </div>

          <h2>Par catégorie</h2>
          {tableau.parCategorie.length === 0 ? (
            <p>Aucune vente pour l'instant.</p>
          ) : (
            <table>
              <thead><tr><th>Catégorie</th><th>Places</th><th>Montant</th></tr></thead>
              <tbody>
                {tableau.parCategorie.map((c) => (
                  <tr key={c.categorie}><td>{c.categorie}</td><td>{c.places}</td><td>{montant(c.montantCentimes)}</td></tr>
                ))}
              </tbody>
            </table>
          )}

          <h2>File d'attente</h2>
          <p>
            {tableau.file.entrees} entrées, dont {tableau.file.doublons} en double ramenées à leur première position ;
            {' '}{tableau.file.admis} admis. Les abandons ne sont pas publiés par la file : « en attente » est un maximum.
          </p>

          <h2>Dernières minutes</h2>
          {minutes.length === 0 ? (
            <p>Rien pour l'instant.</p>
          ) : (
            <table>
              <thead><tr><th>Minute</th><th>Places vendues</th><th></th><th>Montant</th><th>Entrées</th><th>Admis</th></tr></thead>
              <tbody>
                {minutes.map((m) => (
                  <tr key={m.minute}>
                    <td>{heure(m.minute)}</td>
                    <td>{m.places}</td>
                    <td className="barre"><span style={{ width: `${(100 * m.places) / maxPlaces}%` }} /></td>
                    <td>{montant(m.montantCentimes)}</td>
                    <td>{m.entrees}</td>
                    <td>{m.admis}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </>
      )}
    </>
  );
}
