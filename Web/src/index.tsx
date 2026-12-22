import ReactDOM from 'react-dom/client';
import { GoogleOAuthProvider } from '@react-oauth/google';
import './index.css';
import App from './App';
import { getGoogleClientId } from './utils/authSession';

const googleClientId = getGoogleClientId();
const root = ReactDOM.createRoot(document.getElementById('root')!);

root.render(
  googleClientId ? (
    <GoogleOAuthProvider clientId={googleClientId}>
      <App />
    </GoogleOAuthProvider>
  ) : (
    <App />
  )
);
