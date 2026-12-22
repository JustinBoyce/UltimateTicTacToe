import { useState } from 'react';
import Avatar from './Avatar';
import GoogleSignInButton from './GoogleSignInButton';
import {
  AccountSummary,
  AiDifficulty,
  AuthUser,
  CreateAiRoomPayload,
  CreateRoomPayload,
  JoinRoomPayload,
  PreferredRole,
} from '../types';
import { normalizeRoomId, isValidRoomId, ROOM_ID_LENGTH } from '../utils/roomId';

interface RoomManagerProps {
  onCreateRoom: (payload: CreateRoomPayload) => void;
  onCreateAiRoom: (payload: CreateAiRoomPayload) => void;
  onJoinRoom: (payload: JoinRoomPayload) => void;
  disabled?: boolean;
  authUser: AuthUser | null;
  authBusy: boolean;
  googleConfiguredOnServer: boolean;
  googleNonce: string | null;
  accountSummary: AccountSummary | null;
  onSignInWithGoogle: (idToken: string) => void;
  onOpenAccountModal: () => void;
}

const DIFFICULTIES: { value: AiDifficulty; label: string }[] = [
  { value: 'EASY', label: 'Easy' },
  { value: 'MEDIUM', label: 'Medium' },
  { value: 'HARD', label: 'Hard' },
];

const ROLES: { value: PreferredRole; label: string }[] = [
  { value: 'X', label: 'X (First)' },
  { value: 'O', label: 'O (Second)' },
  { value: 'RANDOM', label: 'Random' },
];

export default function RoomManager({
  onCreateRoom,
  onCreateAiRoom,
  onJoinRoom,
  disabled,
  authUser,
  authBusy,
  googleConfiguredOnServer,
  googleNonce,
  accountSummary,
  onSignInWithGoogle,
  onOpenAccountModal,
}: RoomManagerProps) {
  const [joinRoomId, setJoinRoomId] = useState<string>('');
  const [difficulty, setDifficulty] = useState<AiDifficulty>('MEDIUM');
  const [preferredRole, setPreferredRole] = useState<PreferredRole>('X');

  const handleCreateRoom = () => {
    onCreateRoom({
      type: 'CLIENT',
      message: 'Creating room',
    });
  };

  const handleCreateAiRoom = () => {
    onCreateAiRoom({
      type: 'CLIENT',
      difficulty,
      preferredRole,
      message: 'Creating AI room',
    });
  };

  const handleJoinRoom = () => {
    const room = normalizeRoomId(joinRoomId);
    if (room && isValidRoomId(room)) {
      onJoinRoom({
        type: 'CLIENT',
        room,
        message: 'Joining room',
      });
    }
  };

  const overallStats = accountSummary?.stats?.overall;

  return (
    <div className="room-manager">
      <h2>Ultimate Tic Tac Toe</h2>

      <div className="account-lobby-card">
        {authUser ? (
          <div className="account-lobby-signed-in">
            <div className="account-lobby-identity">
              <Avatar
                name={authUser.displayName}
                avatarUrl={authUser.avatarUrl}
                size="md"
              />
              <div className="account-lobby-text">
                <div className="account-lobby-greeting">
                  Signed in as <strong>{authUser.displayName}</strong>
                </div>
                {overallStats && (
                  <div className="account-lobby-stats-strip">
                    <span>{overallStats.wins}W</span>
                    <span>·</span>
                    <span>{overallStats.losses}L</span>
                    <span>·</span>
                    <span>{overallStats.draws}D</span>
                    <span>({overallStats.played} games)</span>
                  </div>
                )}
              </div>
            </div>
            <button
              type="button"
              className="account-lobby-profile-button"
              onClick={onOpenAccountModal}
            >
              Profile &amp; History
            </button>
          </div>
        ) : (
          <div className="account-lobby-guest">
            <div className="account-lobby-guest-text">
              <strong>Playing as Guest</strong> — sign in with Google to save your
              stats, match history, and display name.
            </div>
            <GoogleSignInButton
              onCredential={onSignInWithGoogle}
              disabled={Boolean(disabled) || authBusy}
              googleConfiguredOnServer={googleConfiguredOnServer}
              googleNonce={googleNonce}
            />
          </div>
        )}
      </div>

      <div className="room-input-group">
        <button
          onClick={handleCreateRoom}
          disabled={disabled}
          className="room-button room-button-create"
        >
          Create Room
        </button>
        <input
          id="join-room-code"
          name="roomCode"
          type="text"
          placeholder="Enter room code"
          aria-label="Room code"
          value={joinRoomId}
          onChange={(e) => setJoinRoomId(e.target.value.toUpperCase())}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && joinRoomId.trim()) {
              handleJoinRoom();
            }
          }}
          disabled={disabled}
          className="room-input"
          maxLength={ROOM_ID_LENGTH}
          autoCapitalize="characters"
        />
        <button
          onClick={handleJoinRoom}
          disabled={disabled || !isValidRoomId(joinRoomId)}
          className="room-button"
        >
          Join Room
        </button>
      </div>

      <div className="ai-setup-section">
        <h3>Play vs Computer</h3>
        <div className="ai-option-group">
          <span className="ai-option-label">Difficulty</span>
          <div className="ai-option-buttons" role="group" aria-label="AI difficulty">
            {DIFFICULTIES.map((opt) => (
              <button
                key={opt.value}
                type="button"
                className={`ai-option-button ${difficulty === opt.value ? 'selected' : ''}`}
                onClick={() => setDifficulty(opt.value)}
                disabled={disabled}
                aria-pressed={difficulty === opt.value}
              >
                {opt.label}
              </button>
            ))}
          </div>
        </div>
        <div className="ai-option-group">
          <span className="ai-option-label">Play as</span>
          <div className="ai-option-buttons" role="group" aria-label="Preferred mark">
            {ROLES.map((opt) => (
              <button
                key={opt.value}
                type="button"
                className={`ai-option-button ${preferredRole === opt.value ? 'selected' : ''}`}
                onClick={() => setPreferredRole(opt.value)}
                disabled={disabled}
                aria-pressed={preferredRole === opt.value}
              >
                {opt.label}
              </button>
            ))}
          </div>
        </div>
        <button
          type="button"
          onClick={handleCreateAiRoom}
          disabled={disabled}
          className="room-button ai-start-button"
        >
          Start vs Computer
        </button>
      </div>
    </div>
  );
}
