const AUTH_SESSION_STORAGE_KEY = 'uttt_auth_session_token';

export function getGoogleClientId(): string | null {
  const raw = import.meta.env.VITE_GOOGLE_CLIENT_ID?.trim();
  return raw ? raw : null;
}

export function saveAuthSessionToken(token: string): void {
  if (!token) return;
  try {
    localStorage.setItem(AUTH_SESSION_STORAGE_KEY, token);
  } catch {
    // Ignore storage quota/privacy mode failures
  }
}

export function loadAuthSessionToken(): string | null {
  try {
    const raw = localStorage.getItem(AUTH_SESSION_STORAGE_KEY);
    return raw && raw.trim() ? raw.trim() : null;
  } catch {
    return null;
  }
}

export function clearAuthSessionToken(): void {
  try {
    localStorage.removeItem(AUTH_SESSION_STORAGE_KEY);
  } catch {
    // Ignore storage failures
  }
}

export function subscribeAuthTokenStorageChange(
  onChange: (newToken: string | null) => void,
): () => void {
  const handler = (event: StorageEvent) => {
    if (event.key !== AUTH_SESSION_STORAGE_KEY) return;
    onChange(event.newValue && event.newValue.trim() ? event.newValue.trim() : null);
  };
  window.addEventListener('storage', handler);
  return () => window.removeEventListener('storage', handler);
}
