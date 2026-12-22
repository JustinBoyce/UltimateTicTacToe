import Avatar from './Avatar';
import type { PlayerIdentity, PlayerRole, RoomPlayers } from '../types';

export interface MatchPlayersBarProps {
  players: RoomPlayers | null;
  playerRole: PlayerRole;
  xIsNext: boolean;
  isInGame: boolean;
  gameIsTerminal: boolean;
}

function PlayerCard({
  role,
  identity,
  isYou,
  isActiveTurn,
}: {
  role: 'X' | 'O';
  identity: PlayerIdentity | null;
  isYou: boolean;
  isActiveTurn: boolean;
}) {
  const displayName = identity?.displayName ?? 'Waiting for opponent…';
  const isWaiting = !identity;

  return (
    <div
      className={`match-player-card role-${role.toLowerCase()} ${
        isActiveTurn ? 'active-turn' : ''
      } ${isWaiting ? 'waiting' : ''}`}
    >
      <span className={`match-player-mark mark-${role.toLowerCase()}`}>{role}</span>
      <Avatar
        name={identity ? identity.displayName : '?'}
        avatarUrl={identity?.avatarUrl}
        size="sm"
        isAi={Boolean(identity?.isAi)}
        isGuest={Boolean(identity?.isGuest) || isWaiting}
      />
      <div className="match-player-info">
        <span className="match-player-name">
          {displayName}
          {isYou && <span className="match-player-you"> (You)</span>}
        </span>
      </div>
    </div>
  );
}

export default function MatchPlayersBar({
  players,
  playerRole,
  xIsNext,
  isInGame,
  gameIsTerminal,
}: MatchPlayersBarProps) {
  if (!players) return null;

  const showTurn = isInGame && !gameIsTerminal;

  return (
    <div className="match-players-bar" aria-label="Players in room">
      <PlayerCard
        role="X"
        identity={players.X}
        isYou={playerRole === 'X'}
        isActiveTurn={showTurn && xIsNext}
      />
      <span className="match-players-vs">vs</span>
      <PlayerCard
        role="O"
        identity={players.O}
        isYou={playerRole === 'O'}
        isActiveTurn={showTurn && !xIsNext}
      />
    </div>
  );
}
