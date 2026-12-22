import type { MutableRefObject, Dispatch, SetStateAction } from 'react';
import type { Socket } from 'socket.io-client';
import type {
  AccountSummary,
  AiDifficulty,
  AuthUser,
  BoardState,
  Message,
  CreateRoomPayload,
  CreateAiRoomPayload,
  JoinRoomPayload,
  SendMessagePayload,
  GameMode,
  PlayerRole,
  RoomPlayers,
  RoomStatus,
} from '../../types';
import type { RoomReconnectApi } from './useRoomReconnect';

export interface FetchAccountSummaryOptions {
  offset?: number;
  limit?: number;
  append?: boolean;
}

export interface UseGameSessionResult {
  isConnected: boolean;
  currentRoom: string | null;
  playerRole: PlayerRole;
  roomStatus: RoomStatus | null;
  roomPlayers: RoomPlayers | null;
  gameMode: GameMode;
  aiDifficulty: AiDifficulty | null;
  aiRole: PlayerRole;
  gameHistory: BoardState[];
  chatMessages: Message[];
  errorMessage: string | null;
  statusMessage: string;
  isInGame: boolean;
  gameIsTerminal: boolean;
  authUser: AuthUser | null;
  authBusy: boolean;
  authError: string | null;
  googleConfiguredOnServer: boolean;
  googleNonce: string | null;
  accountSummary: AccountSummary | null;
  accountSummaryLoading: boolean;
  dismissError: () => void;
  dismissAuthError: () => void;
  signInWithGoogle: (idToken: string) => void;
  signOut: () => void;
  updateDisplayName: (displayName: string) => void;
  fetchAccountSummary: (options?: FetchAccountSummaryOptions) => void;
  createRoom: (payload: CreateRoomPayload) => void;
  createAiRoom: (payload: CreateAiRoomPayload) => void;
  joinRoom: (payload: JoinRoomPayload) => void;
  sendMessage: (payload: SendMessagePayload) => void;
  resetBoard: () => void;
  setAlmostWon: () => void;
  leaveRoom: () => void;
}

export interface GameSessionSocketContext {
  socket: Socket;
  refs: {
    currentRoomRef: MutableRefObject<string | null>;
    playerRoleRef: MutableRefObject<PlayerRole>;
    authUserRef: MutableRefObject<AuthUser | null>;
    pendingHistoryAppendRef: MutableRefObject<boolean>;
    wasTerminalRef: MutableRefObject<boolean>;
  };
  reconnect: RoomReconnectApi;
  setters: {
    setIsConnected: Dispatch<SetStateAction<boolean>>;
    setCurrentRoom: Dispatch<SetStateAction<string | null>>;
    setPlayerRole: Dispatch<SetStateAction<PlayerRole>>;
    setRoomStatus: Dispatch<SetStateAction<RoomStatus | null>>;
    setRoomPlayers: Dispatch<SetStateAction<RoomPlayers | null>>;
    setGameMode: Dispatch<SetStateAction<GameMode>>;
    setAiDifficulty: Dispatch<SetStateAction<AiDifficulty | null>>;
    setAiRole: Dispatch<SetStateAction<PlayerRole>>;
    setGameHistory: Dispatch<SetStateAction<BoardState[]>>;
    setChatMessages: Dispatch<SetStateAction<Message[]>>;
    setErrorMessage: Dispatch<SetStateAction<string | null>>;
    setStatusMessage: Dispatch<SetStateAction<string>>;
    setAuthUser: Dispatch<SetStateAction<AuthUser | null>>;
    setAuthBusy: Dispatch<SetStateAction<boolean>>;
    setAuthError: Dispatch<SetStateAction<string | null>>;
    setGoogleConfiguredOnServer: Dispatch<SetStateAction<boolean>>;
    setGoogleNonce: Dispatch<SetStateAction<string | null>>;
    setAccountSummary: Dispatch<SetStateAction<AccountSummary | null>>;
    setAccountSummaryLoading: Dispatch<SetStateAction<boolean>>;
  };
  resetLobbyState: () => void;
  requestAccountSummary: (options?: FetchAccountSummaryOptions) => void;
}
