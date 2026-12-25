import { Navigate, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import LoadingScreen from '../components/LoadingScreen';
import Page403 from '../pages/Page403';
import { loginPathFor } from '../utils/returnTo';

// Map path prefix → required role
const ROLE_PREFIX_MAP = {
  '/admin': 'admin',
  '/seller': 'seller',
  '/bidder': 'bidder',
};

export default function AuthGuard({ children }) {
  const { isAuthenticated, isInitialized, user } = useAuth();
  const location = useLocation();

  if (!isInitialized) return <LoadingScreen />;

  // Not signed in → login, then come back to this page
  if (!isAuthenticated || !user) return <Navigate to={loginPathFor(location)} replace />;

  const matchedPrefix = Object.keys(ROLE_PREFIX_MAP).find((prefix) =>
    location.pathname.startsWith(prefix)
  );

  // Signed in with the wrong role → explain instead of pretending the page is missing
  if (matchedPrefix && user.roleName?.toLowerCase() !== ROLE_PREFIX_MAP[matchedPrefix]) {
    return <Page403 />;
  }

  return <>{children}</>;
}
