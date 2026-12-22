import { GoogleLogin } from '@react-oauth/google';
import { getGoogleClientId } from '../utils/authSession';

export interface GoogleSignInButtonProps {
  onCredential: (idToken: string) => void;
  onError?: (message: string) => void;
  disabled?: boolean;
  googleConfiguredOnServer?: boolean;
  googleNonce?: string | null;
}

export default function GoogleSignInButton({
  onCredential,
  onError,
  disabled = false,
  googleConfiguredOnServer = true,
  googleNonce = null,
}: GoogleSignInButtonProps) {
  const clientId = getGoogleClientId();

  if (!clientId) {
    return (
      <div className="google-signin-unconfigured">
        Google Sign-In is not configured yet (set <code>VITE_GOOGLE_CLIENT_ID</code>).
        You can play as a Guest anytime.
      </div>
    );
  }

  if (!googleConfiguredOnServer) {
    return (
      <div className="google-signin-unconfigured">
        Backend Google Sign-In is not configured yet (set <code>GOOGLE_CLIENT_IDS</code>).
        You can play as a Guest anytime.
      </div>
    );
  }

  if (!googleNonce) {
    return (
      <div className="google-signin-wrapper disabled" aria-disabled={true}>
        <span className="account-busy-text">Preparing Google Sign-In…</span>
      </div>
    );
  }

  return (
    <div
      className={`google-signin-wrapper ${disabled ? 'disabled' : ''}`}
      aria-disabled={disabled}
    >
      <GoogleLogin
        key={googleNonce}
        nonce={googleNonce}
        onSuccess={(response) => {
          if (disabled) return;
          if (response.credential) {
            onCredential(response.credential);
          } else {
            onError?.('Google did not return an ID token. Please try again.');
          }
        }}
        onError={() => {
          onError?.('Google sign-in was cancelled or failed. Please try again.');
        }}
        theme="outline"
        size="medium"
        shape="pill"
        text="signin_with"
        useOneTap={false}
      />
    </div>
  );
}
