import type { AiDifficulty, GameMode, PlayerRole } from '../types';

export interface AppHeaderProps {
  isConnected: boolean;
  statusMessage: string;
  currentRoom: string | null;
  playerRole: PlayerRole;
  gameMode: GameMode;
  aiDifficulty: AiDifficulty | null;
  errorMessage: string | null;
  onDismissError: () => void;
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
  onDismissError,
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
      </div>
      {errorMessage && (
        <div className="error-message" onClick={onDismissError}>
          ⚠️ {errorMessage} (click to dismiss)
        </div>
      )}
    </div>
  );
}
