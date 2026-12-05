import { Routes, Route, Navigate } from 'react-router-dom';
import { useAuthStore } from './stores/authStore';
import AppShell from './components/layout/AppShell';
import LoginPage from './pages/LoginPage';
import AuthCallbackPage from './pages/AuthCallbackPage';
import HomePage from './pages/HomePage';
import ProfilePage from './pages/ProfilePage';
import TeamPage from './pages/TeamPage';
import SearchPage from './pages/SearchPage';
import GroupPage from './pages/GroupPage';
import PagePage from './pages/PagePage';
import MessagesPage from './pages/MessagesPage';
import AboutPage from './pages/AboutPage';
import AdminPage from './pages/AdminPage';
import PostPage from './pages/PostPage';
import SetupPage from './pages/SetupPage';
import OrgPage from './pages/OrgPage';
import SupportPage from './pages/SupportPage';

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const isAuthenticated = useAuthStore((s) => !!s.token || !!s.debugUserId);
  if (!isAuthenticated) return <Navigate to="/login" replace />;
  return <>{children}</>;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/auth/callback" element={<AuthCallbackPage />} />
      <Route path="/setup/:token" element={<SetupPage />} />
      <Route
        path="/*"
        element={
          <ProtectedRoute>
            <AppShell>
              <Routes>
                <Route path="/" element={<HomePage />} />
                <Route path="/post/:id" element={<PostPage />} />
                <Route path="/profile/:id" element={<ProfilePage />} />
                <Route path="/team/:id" element={<TeamPage />} />
                <Route path="/group/:id" element={<GroupPage />} />
                <Route path="/page/:id" element={<PagePage />} />
                <Route path="/messages" element={<MessagesPage />} />
                <Route path="/messages/:conversationId" element={<MessagesPage />} />
                <Route path="/search" element={<SearchPage />} />
                <Route path="/org" element={<OrgPage />} />
                <Route path="/about" element={<AboutPage />} />
                <Route path="/support" element={<SupportPage />} />
                <Route path="/admin/*" element={<AdminPage />} />
              </Routes>
            </AppShell>
          </ProtectedRoute>
        }
      />
    </Routes>
  );
}
