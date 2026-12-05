import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuthStore } from '../stores/authStore';

/**
 * Landing page after the backend completed the OIDC login. The backend redirects here with the
 * app JWT in the URL fragment (#token=...&userId=...&username=...&admin=...), which never reaches
 * server logs. Store it, clear the fragment, go home.
 */
export default function AuthCallbackPage() {
  const navigate = useNavigate();
  const login = useAuthStore((s) => s.login);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const params = new URLSearchParams(window.location.hash.replace(/^#/, ''));
    const token = params.get('token');
    const userId = Number(params.get('userId'));
    const username = params.get('username');
    // Drop the token from the address bar / history entry right away.
    window.history.replaceState(null, '', window.location.pathname);

    if (!token || !userId || !username) {
      setFailed(true);
      navigate('/login?error=oidc', { replace: true });
      return;
    }
    login(token, userId, username, params.get('admin') === 'true');
    navigate('/', { replace: true });
  }, [login, navigate]);

  return (
    <div className="min-h-screen flex items-center justify-center text-sm text-gray-500">
      {failed ? 'Sign-in failed.' : 'Signing you in…'}
    </div>
  );
}
