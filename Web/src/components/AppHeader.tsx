import Avatar from './Avatar';
import type { AiDifficulty, AuthUser, GameMode, PlayerRole } from '../types';

export interface AppHeaderProps {
  isConnected: boolean;
  statusMessage: string;
  currentRoom: string | null;
  playerRole: PlayerRole;
  gameMode: GameMode;
  aiDifficulty: AiDifficulty | null;
  errorMessage: string | null;
  authUser: AuthUser | null;
  authError: string | null;
  onDismissError: () => void;
  onDismissAuthError: () => void;
  onOpenAccountModal: () => void;
}

function formatDifficulty(difficulty: AiDifficulty | null): string {
  if (!difficulty) return '';
  return difficulty.charAt(0) + difficulty.slice(1).toLowerCase();
}

export default function AppHeader({
  isConnected,
  statusMessage,
  currentRoom,
  playerRole,
  gameMode,
  aiDifficulty,
  errorMessage,
  authUser,
  authError,
  onDismissError,
  onDismissAuthError,
  onOpenAccountModal,
}: AppHeaderProps) {
  return (
    <div className="app-header">
      <div className="status-bar">
        <span
          className={`status-indicator ${isConnected ? 'connected' : 'disconnected'}`}
        >
          {isConnected ? '●' : '○'}
        </span>
        <span className="status-text">{statusMessage}</span>
        {currentRoom && <span className="room-id">Room: {currentRoom}</span>}
        {currentRoom && gameMode === 'AI' && (
          <span className="ai-badge">
            vs Computer{aiDifficulty ? ` (${formatDifficulty(aiDifficulty)})` : ''}
          </span>
        )}
        {playerRole && (
          <span className="player-role">You are: {playerRole}</span>
        )}
        <div className="account-header-control">
          {authUser ? (
            <button
              type="button"
              className="account-profile-pill"
              onClick={onOpenAccountModal}
              aria-label="Open account profile and stats"
            >
              <Avatar
                name={authUser.displayName}
                avatarUrl={authUser.avatarUrl}
                size="xs"
              />
              <span className="account-pill-name">{authUser.displayName}</span>
            </button>
          ) : (
            <button
              type="button"
              className="account-signin-header-button"
              onClick={onOpenAccountModal}
              disabled={!isConnected}
            >
              Sign in
            </button>
          )}
        </div>
      </div>
      {errorMessage && (
        <div className="error-message" onClick={onDismissError}>
          ⚠️ {errorMessage} (click to dismiss)
        </div>
      )}
      {authError && (
        <div className="auth-error-banner" onClick={onDismissAuthError}>
          ⚠️ {authError} (click to dismiss)
        </div>
      )}
    </div>
  );
}
