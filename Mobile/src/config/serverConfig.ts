import AsyncStorage from '@react-native-async-storage/async-storage';

export const PROD_SOCKET_URL = 'https://utttapi-production.up.railway.app';
const CUSTOM_URL_STORAGE_KEY = 'uttt_custom_socket_url';

export function getDefaultSocketUrl(): string {
  const envUrl = process.env.EXPO_PUBLIC_SOCKET_URL?.trim();
  if (envUrl) {
    return normalizeServerUrl(envUrl);
  }
  return PROD_SOCKET_URL;
}

function isLocalOrPrivateHost(hostWithOptionalPort: string): boolean {
  const hostOnly = hostWithOptionalPort
    .split('/')[0]
    .replace(/^\[([^\]]+)\](?::\d+)?$/, '$1')
    .replace(/:\d+$/, '')
    .toLowerCase();
  return (
    hostOnly === 'localhost' ||
    hostOnly === '127.0.0.1' ||
    hostOnly === '::1' ||
    hostOnly.endsWith('.local') ||
    /^10\./.test(hostOnly) ||
    /^192\.168\./.test(hostOnly) ||
    /^172\.(1[6-9]|2\d|3[01])\./.test(hostOnly)
  );
}

export function normalizeServerUrl(raw: string): string {
  const trimmed = raw.trim().replace(/\/+$/, '');
  if (!trimmed) return '';
  if (/^https?:\/\//i.test(trimmed)) {
    return trimmed;
  }
  const defaultScheme = isLocalOrPrivateHost(trimmed) ? 'http://' : 'https://';
  return `${defaultScheme}${trimmed}`;
}

export function isValidServerUrl(raw: string): boolean {
  const normalized = normalizeServerUrl(raw);
  if (!normalized) return false;
  try {
    const parsed = new URL(normalized);
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  } catch {
    return false;
  }
}

export async function loadCustomSocketUrl(): Promise<string | null> {
  try {
    const value = await AsyncStorage.getItem(CUSTOM_URL_STORAGE_KEY);
    if (!value) return null;
    const normalized = normalizeServerUrl(value);
    return isValidServerUrl(normalized) ? normalized : null;
  } catch {
    return null;
  }
}

export async function saveCustomSocketUrl(url: string | null): Promise<void> {
  try {
    if (!url || !url.trim()) {
      await AsyncStorage.removeItem(CUSTOM_URL_STORAGE_KEY);
      return;
    }
    const normalized = normalizeServerUrl(url);
    await AsyncStorage.setItem(CUSTOM_URL_STORAGE_KEY, normalized);
  } catch {
    // Non-fatal if storage is unavailable
  }
}

export async function resolveActiveSocketUrl(): Promise<{
  url: string;
  isCustom: boolean;
}> {
  const custom = await loadCustomSocketUrl();
  if (custom) {
    return { url: custom, isCustom: true };
  }
  return { url: getDefaultSocketUrl(), isCustom: false };
}
