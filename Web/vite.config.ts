import { defineConfig, loadEnv, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';

function resolveSocketOrigins(rawUrl: string | undefined, isDev: boolean): string[] {
  const origins = new Set<string>();
  const urlStr = rawUrl?.trim() || (isDev ? 'http://localhost:8085' : '');
  if (urlStr) {
    try {
      const parsed = new URL(urlStr);
      origins.add(parsed.origin);
      const wsProtocol = parsed.protocol === 'https:' ? 'wss:' : 'ws:';
      origins.add(`${wsProtocol}//${parsed.host}`);
    } catch {
      // Runtime validation in socket.ts handles invalid URLs
    }
  }
  if (isDev) {
    origins.add('http://localhost:*');
    origins.add('ws://localhost:*');
    origins.add('http://127.0.0.1:*');
    origins.add('ws://127.0.0.1:*');
  }
  return Array.from(origins);
}

function buildContentSecurityPolicy(mode: string, isDev: boolean): string {
  const env = loadEnv(mode, process.cwd(), 'VITE_');
  const socketOrigins = resolveSocketOrigins(env.VITE_SOCKET_URL, isDev);
  const scriptSrc = isDev
    ? "'self' 'unsafe-inline' https://accounts.google.com/gsi/client"
    : "'self' https://accounts.google.com/gsi/client";
  const connectSrc = [
    "'self'",
    ...socketOrigins,
    'https://accounts.google.com/gsi/',
  ].join(' ');

  return [
    "default-src 'self'",
    `script-src ${scriptSrc}`,
    "style-src 'self' 'unsafe-inline' https://accounts.google.com/gsi/style",
    "img-src 'self' data: https:",
    "font-src 'self' data:",
    "frame-src https://accounts.google.com/",
    `connect-src ${connectSrc}`,
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
  ].join('; ');
}

function cspMetaPlugin(mode: string, isDev: boolean): Plugin {
  const csp = buildContentSecurityPolicy(mode, isDev);
  return {
    name: 'uttt-csp-meta',
    transformIndexHtml() {
      return [
        {
          tag: 'meta',
          attrs: {
            'http-equiv': 'Content-Security-Policy',
            content: csp,
          },
          injectTo: 'head-prepend',
        },
      ];
    },
  };
}

// https://vitejs.dev/config/
export default defineConfig(({ command, mode }) => {
  const isDev = command === 'serve';
  return {
    plugins: [react(), cspMetaPlugin(mode, isDev)],
    base: '/UltimateTicTacToe/',
    build: {
      sourcemap: isDev,
    },
  };
});

