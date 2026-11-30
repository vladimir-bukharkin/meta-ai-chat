// Auth: OIDC Authorization Code + PKCE (prod, Keycloak) или dev-login (mock-профиль Java).
import { UserManager, type User } from 'oidc-client-ts';

const issuer = import.meta.env.VITE_OIDC_ISSUER as string | undefined;
const clientId = (import.meta.env.VITE_OIDC_CLIENT_ID as string | undefined) ?? 'metachat-spa';

export const oidcEnabled = Boolean(issuer);

const userManager = oidcEnabled
  ? new UserManager({
      authority: issuer!,
      client_id: clientId,
      redirect_uri: `${window.location.origin}/callback`,
      response_type: 'code',
      scope: 'openid profile email',
      automaticSilentRenew: true,
    })
  : null;

const DEV_TOKEN_KEY = 'metachat.devToken';

export async function getToken(): Promise<string | null> {
  if (userManager) {
    const user: User | null = await userManager.getUser();
    if (user && !user.expired) return user.access_token;
    return null;
  }
  return localStorage.getItem(DEV_TOKEN_KEY);
}

export async function login(): Promise<void> {
  if (userManager) {
    await userManager.signinRedirect();
    return;
  }
  // dev-профиль выбирается на экране Login
}

export function devLogin(role: 'architect' | 'admin'): void {
  localStorage.setItem(DEV_TOKEN_KEY, `dev-${role}`);
}

export async function handleCallback(): Promise<void> {
  if (userManager && window.location.pathname === '/callback') {
    await userManager.signinRedirectCallback();
    window.history.replaceState({}, '', '/');
  }
}

export async function logout(): Promise<void> {
  if (userManager) {
    await userManager.signoutRedirect();
    return;
  }
  localStorage.removeItem(DEV_TOKEN_KEY);
}