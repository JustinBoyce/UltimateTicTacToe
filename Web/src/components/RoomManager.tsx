import { useState } from 'react';
import {
  AiDifficulty,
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

  return (
    <div className="room-manager">
      <h2>Ultimate Tic Tac Toe</h2>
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
