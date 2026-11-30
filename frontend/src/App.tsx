import { useCallback, useEffect, useState } from 'react';
import { api } from './api';
import { devLogin, getToken, logout, oidcEnabled, login } from './auth';
import type { Me } from './types';
import ChatPage from './components/ChatPage';
import AdminPage from './components/AdminPage';

export default function App() {
  const [me, setMe] = useState<Me | null>(null);
  const [checked, setChecked] = useState(false);
  const [page, setPage] = useState<'chat' | 'admin'>('chat');

  const refreshMe = useCallback(async () => {
    const token = await getToken();
    if (!token) {
      setMe(null);
      setChecked(true);
      return;
    }
    try {
      setMe(await api.me());
    } catch {
      setMe(null);
    }
    setChecked(true);
  }, []);

  useEffect(() => {
    refreshMe();
  }, [refreshMe]);

  if (!checked) return <div className="center">Загрузка…</div>;

  if (!me) {
    return (
      <div className="center login">
        <h1>MetaChat</h1>
        <p>ИИ-чат для ИТ-архитекторов</p>
        {oidcEnabled ? (
          <button onClick={() => login()}>Войти через Keycloak</button>
        ) : (
          <>
            <p className="hint">Dev-контур (mock-auth):</p>
            <button onClick={() => { devLogin('architect'); refreshMe(); }}>Войти как архитектор</button>
            <button onClick={() => { devLogin('admin'); refreshMe(); }}>Войти как админ</button>
          </>
        )}
      </div>
    );
  }

  return (
    <div className="app">
      <header>
        <strong>MetaChat</strong>
        <nav>
          <button className={page === 'chat' ? 'active' : ''} onClick={() => setPage('chat')}>Чат</button>
          {me.role === 'admin' && (
            <button className={page === 'admin' ? 'active' : ''} onClick={() => setPage('admin')}>Админ</button>
          )}
        </nav>
        <span className="user">{me.username} ({me.role})</span>
        <button onClick={async () => { await logout(); setMe(null); setPage('chat'); }}>Выйти</button>
      </header>
      {/* Админ-страница только для admin: иначе stale page='admin' после logout рендерил её следующему не-админу. */}
      {page === 'admin' && me.role === 'admin' ? <AdminPage /> : <ChatPage />}
    </div>
  );
}