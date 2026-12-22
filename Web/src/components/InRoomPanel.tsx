import Game from '../game/Game';
import Chat from './Chat';
import GameControls from './GameControls';
import MatchPlayersBar from './MatchPlayersBar';
import type {
  BoardState,
  GameMode,
  Message,
  PlayerRole,
  RoomPlayers,
  SendMessagePayload,
} from '../types';

export interface InRoomPanelProps {
  isConnected: boolean;
  isInGame: boolean;
  gameIsTerminal: boolean;
  currentRoom: string;
  playerRole: PlayerRole;
  roomPlayers: RoomPlayers | null;
  gameMode: GameMode;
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
  roomPlayers,
  gameMode,
  gameHistory,
  chatMessages,
  onResetBoard,
  onSetAlmostWon,
  onLeaveRoom,
  onSendMessage,
}: InRoomPanelProps) {
  const isAiGame = gameMode === 'AI';
  const latestBoard = gameHistory[gameHistory.length - 1];
  const xIsNext = latestBoard ? latestBoard.xIsNext : true;

  return (
    <div className="game-container">
      <MatchPlayersBar
        players={roomPlayers}
        playerRole={playerRole}
        xIsNext={xIsNext}
        isInGame={isInGame}
        gameIsTerminal={gameIsTerminal}
      />

      {isInGame && (
        <>
          {!gameIsTerminal && (
            <GameControls
              onResetBoard={onResetBoard}
              onSetAlmostWon={import.meta.env.DEV ? onSetAlmostWon : undefined}
            />
          )}
          <Game
            history={gameHistory}
            playerRole={playerRole}
            currentRoom={currentRoom}
            isAiGame={isAiGame}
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
