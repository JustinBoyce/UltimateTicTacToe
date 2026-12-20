import Game from '../game/Game';
import Chat from './Chat';
import GameControls from './GameControls';
import type {
  AiDifficulty,
  BoardState,
  GameMode,
  Message,
  PlayerRole,
  SendMessagePayload,
} from '../types';

export interface InRoomPanelProps {
  isConnected: boolean;
  isInGame: boolean;
  gameIsTerminal: boolean;
  currentRoom: string;
  playerRole: PlayerRole;
  gameMode: GameMode;
  aiDifficulty: AiDifficulty | null;
  gameHistory: BoardState[];
  chatMessages: Message[];
  onResetBoard: () => void;
  onSetAlmostWon: () => void;
  onLeaveRoom: () => void;
  onSendMessage: (payload: SendMessagePayload) => void;
}

export default function InRoomPanel({
  isConnected,
  isInGame,
  gameIsTerminal,
  currentRoom,
  playerRole,
  gameMode,
  aiDifficulty,
  gameHistory,
  chatMessages,
  onResetBoard,
  onSetAlmostWon,
  onLeaveRoom,
  onSendMessage,
}: InRoomPanelProps) {
  const isAiGame = gameMode === 'AI';

  return (
    <div className="game-container">
      {isInGame && (
        <>
          {!gameIsTerminal && (
            <GameControls
              onResetBoard={onResetBoard}
              onSetAlmostWon={onSetAlmostWon}
            />
          )}
          <Game
            history={gameHistory}
            playerRole={playerRole}
            currentRoom={currentRoom}
            isAiGame={isAiGame}
            aiDifficulty={aiDifficulty}
            onPlayAgain={onResetBoard}
            onBackToLobby={onLeaveRoom}
          />
        </>
      )}

      {!isAiGame && (
        <Chat
          room={currentRoom}
          onSendMessage={onSendMessage}
          messages={chatMessages}
          disabled={!isConnected}
        />
      )}

      <button
        type="button"
        onClick={onLeaveRoom}
        className="leave-room-button"
      >
        Leave Room
      </button>
    </div>
  );
}
