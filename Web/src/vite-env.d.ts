/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Full origin (and optional path) of the Socket.IO server, e.g. http://localhost:8085 */
  readonly VITE_SOCKET_URL?: string;
  /** Public Google OAuth 2.0 Web Client ID (*.apps.googleusercontent.com) */
  readonly VITE_GOOGLE_CLIENT_ID?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
