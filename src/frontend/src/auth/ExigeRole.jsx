import { useSession } from './Session.jsx';

// Affiche l'écran seulement pour le bon rôle (acheteur ou organisateur). C'est un confort d'affichage :
// la vraie protection reste la passerelle et chaque service, qui revérifient le jeton (ADR 0006).
export default function ExigeRole({ role, children }) {
  const session = useSession();
  if (!session.connecte) {
    return (
      <p>
        Connexion nécessaire. <button onClick={session.seConnecter}>Se connecter</button>
      </p>
    );
  }
  if (!session.roles.includes(role)) {
    return <p className="erreur">Cet écran est réservé au rôle « {role} ».</p>;
  }
  return children;
}
