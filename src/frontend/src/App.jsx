import { BrowserRouter, Link, Route, Routes } from 'react-router';
import { useSession } from './auth/Session.jsx';
import Accueil from './pages/Accueil.jsx';

// Chaque écran a sa route : on ajoute la sienne ici (file d'attente, réservation, tableau de bord organisateur).
// Un écran réservé à un rôle s'enveloppe dans <ExigeRole role="...">.
export default function App() {
  const session = useSession();
  return (
    <BrowserRouter>
      <header className="entete">
        <Link to="/" className="marque">TicketRush</Link>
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
          <Route path="*" element={<p>Page introuvable.</p>} />
        </Routes>
      </main>
    </BrowserRouter>
  );
}
