import React from 'react';
import ReactDOM from 'react-dom/client';
import App from './App';
import { handleCallback } from './auth';
import './styles.css';

handleCallback().finally(() => {
  ReactDOM.createRoot(document.getElementById('root')!).render(
    <React.StrictMode>
      <App />
    </React.StrictMode>,
  );
});