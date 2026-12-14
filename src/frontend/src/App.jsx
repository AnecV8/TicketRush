import { BrowserRouter, Link, Route, Routes } from 'react-router';
import ExigeRole from './auth/ExigeRole.jsx';
import { useSession } from './auth/Session.jsx';
import Accueil from './pages/Accueil.jsx';
import FicheSpectacle from './pages/FicheSpectacle.jsx';
import FileAttente from './pages/FileAttente.jsx';
import MesVentes from './pages/MesVentes.jsx';
import Reservation from './pages/Reservation.jsx';
import TableauDeBord from './pages/TableauDeBord.jsx';

// Chaque écran a sa route : on ajoute la sienne ici (file d'attente, réservation, tableau de bord organisateur).
// Un écran réservé à un rôle s'enveloppe dans <ExigeRole role="...">.
export default function App() {
  const session = useSession();
  return (
    <BrowserRouter>
      <header className="entete">
        <Link to="/" className="marque">TicketRush</Link>
        {session.roles.includes('organisateur') && <Link to="/organisateur">Mes ventes</Link>}
        {session.connecte ? (
          <>
            <span>{session.nom}</span>
            <button onClick={session.seDeconnecter}>Se déconnecter</button>
          </>
        ) : (
          <button onClick={session.seConnecter}>Se connecter</button>
        )}
      </header>
      <main className="contenu">
        <Routes>
          <Route path="/" element={<Accueil />} />
          <Route path="/spectacles/:spectacleId" element={<FicheSpectacle />} />
          <Route
            path="/ventes/:spectacleId/file"
            element={<ExigeRole role="acheteur"><FileAttente /></ExigeRole>}
          />
          <Route
            path="/ventes/:spectacleId/reservation"
            element={<ExigeRole role="acheteur"><Reservation /></ExigeRole>}
          />
          <Route path="/organisateur" element={<ExigeRole role="organisateur"><MesVentes /></ExigeRole>} />
          <Route
            path="/organisateur/spectacles/:spectacleId"
            element={<ExigeRole role="organisateur"><TableauDeBord /></ExigeRole>}
          />
          <Route path="*" element={<p>Page introuvable.</p>} />
        </Routes>
      </main>
    </BrowserRouter>
  );
}
