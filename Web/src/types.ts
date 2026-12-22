// Type definitions for the Ultimate Tic Tac Toe game

export type SquareValue = 'X' | 'O' | null | '/';
export type PlayerRole = 'X' | 'O' | null;
export type GameMode = 'PVP' | 'AI';
export type AiDifficulty = 'EASY' | 'MEDIUM' | 'HARD';
export type PreferredRole = 'X' | 'O' | 'RANDOM';
export type RoomStatus = 'WAITING_FOR_PLAYER' | 'IN_PROGRESS' | 'WAITING_RECONNECT' | 'ENDED';
export type MessageType = 'SERVER' | 'CLIENT' | 'ROOM_CREATED' | 'PLAYER_JOINED' | 
  'PLAYER_DISCONNECTED' | 'PLAYER_RECONNECTED' | 'ROOM_TIMEOUT' | 'GAME_STARTED';

export interface BoardState {
  squares: SquareValue[][];
  bigSquares: SquareValue[];
  availableBoard: number;
  xIsNext: boolean;
}

export type MoveTuple = [squareIndex: number, boardIndex: number];

export interface State {
  v?: number;
  initial?: BoardState | null;
  moves?: MoveTuple[];
  history?: BoardState[];
}

export interface PlayerIdentity {
  displayName: string;
  avatarUrl: string | null;
  isGuest: boolean;
  isAi: boolean;
}

export interface RoomPlayers {
  X: PlayerIdentity | null;
  O: PlayerIdentity | null;
}

export interface AuthUser {
  id: string;
  displayName: string;
  avatarUrl: string | null;
  email: string | null;
  createdAt: string | null;
}

export type AuthStateReason =
  | 'SIGNED_IN'
  | 'RESTORED'
  | 'PROFILE_UPDATED'
  | 'SIGNED_OUT'
  | 'SESSION_EXPIRED';

export interface AuthStateMessage {
  authenticated: boolean;
  user?: AuthUser | null;
  sessionToken?: string | null;
  reason?: AuthStateReason | null;
  googleConfigured?: boolean;
  googleNonce?: string | null;
}

export interface AuthErrorMessage {
  code: string;
  message: string;
}

export interface RoomPlayersUpdatedMessage {
  type: MessageType;
  room: string;
  players: RoomPlayers;
}

export interface MatchStatsBucket {
  played: number;
  wins: number;
  losses: number;
  draws: number;
}

export interface AccountStats {
  overall: MatchStatsBucket;
  pvp: MatchStatsBucket;
  ai: MatchStatsBucket;
}

export interface MatchHistoryItem {
  id: number;
  roomCode: string;
  gameMode: GameMode;
  aiDifficulty: AiDifficulty | null;
  myRole: 'X' | 'O';
  opponentName: string;
  opponentAvatarUrl: string | null;
  outcome: 'WIN' | 'LOSS' | 'DRAW';
  moveCount: number;
  isDebugModified?: boolean;
  endedAt: string | null;
}

export interface AccountSummary {
  user: AuthUser;
  stats: AccountStats;
  recentMatches: MatchHistoryItem[];
  hasMore: boolean;
}

export interface Message {
  type: MessageType;
  message: string;
  room?: string;
  playerToken?: string;
  senderName?: string;
  senderRole?: PlayerRole;
  senderAvatarUrl?: string | null;
  isSelf?: boolean;
}

export interface RoomMessage extends Message {
  playerRole?: PlayerRole;
  roomStatus: RoomStatus;
  playerToken?: string;
  gameMode?: GameMode;
  aiDifficulty?: AiDifficulty | null;
  aiRole?: PlayerRole;
  players?: RoomPlayers | null;
}

export interface MoveMade {
  type: 'CLIENT';
  room: string;
  i: number;  // Square index (0-8) within the board
  j: number;  // Board index (0-8) within the 3x3 grid
}

export interface StateMessage extends Message {
  state: State;
}

// Client event payloads
export interface CreateRoomPayload {
  type: 'CLIENT';
  room?: string;
  message?: string;
}

export interface CreateAiRoomPayload {
  type: 'CLIENT';
  difficulty: AiDifficulty;
  preferredRole: PreferredRole;
  message?: string;
}

export interface JoinRoomPayload {
  type: 'CLIENT';
  room: string;
  message?: string;
}

export interface ReconnectToRoomPayload {
  type: 'CLIENT';
  room: string;
  playerToken: string;
  message?: string;
}

export interface MoveMadePayload {
  type: 'CLIENT';
  room: string;
  i: number;
  j: number;
}

export interface ResetBoardPayload {
  type: 'CLIENT';
  room: string;
  message?: string;
}

export interface SetAlmostWonPayload {
  type: 'CLIENT';
  room: string;
  message?: string;
}

export interface SendMessagePayload {
  type: 'CLIENT';
  room: string;
  message: string;
}

export type RoomClosedReason = 'opponent_left' | 'self_left';

export interface RoomClosedMessage extends Message {
  reason: RoomClosedReason;
}

export interface LeaveRoomPayload {
  type: 'CLIENT';
  room: string;
  message?: string;
}

