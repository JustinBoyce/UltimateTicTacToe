import { useEffect, useState, useCallback, useRef } from 'react';
import { googleLogout } from '@react-oauth/google';
import getSocket from '../../service/socket';
import { isGameTerminal } from '../../game/gameUtils';
import { createInitialGameHistory } from '../../game/initialGameState';
import { clearRoomSession } from '../../utils/roomSession';
import {
  clearAuthSessionToken,
  subscribeAuthTokenStorageChange,
} from '../../utils/authSession';
import type {
  AccountSummary,
  AiDifficulty,
  AuthUser,
  BoardState,
  Message,
  CreateRoomPayload,
  CreateAiRoomPayload,
  JoinRoomPayload,
  SetAlmostWonPayload,
  SendMessagePayload,
  GameMode,
  PlayerRole,
  RoomPlayers,
  RoomStatus,
  LeaveRoomPayload,
} from '../../types';
import type {
  FetchAccountSummaryOptions,
  UseGameSessionResult,
  GameSessionSocketContext,
} from './types';
import { useRoomReconnect } from './useRoomReconnect';
import { registerGameSessionSocketListeners } from './socketListeners';

export type { UseGameSessionResult } from './types';

declare global {
  interface Window {
    __utttDevLogin?: (payload: {
      subject: string;
      displayName: string;
      email?: string;
      avatarUrl?: string;
    }) => void;
  }
}

export function useGameSession(): UseGameSessionResult {
  const [socket] = useState(() => getSocket());
  const [isConnected, setIsConnected] = useState<boolean>(false);
  const [currentRoom, setCurrentRoom] = useState<string | null>(null);
  const [playerRole, setPlayerRole] = useState<PlayerRole>(null);
  const [roomStatus, setRoomStatus] = useState<RoomStatus | null>(null);
  const [roomPlayers, setRoomPlayers] = useState<RoomPlayers | null>(null);
  const [gameMode, setGameMode] = useState<GameMode>('PVP');
  const [aiDifficulty, setAiDifficulty] = useState<AiDifficulty | null>(null);
  const [aiRole, setAiRole] = useState<PlayerRole>(null);
  const [gameHistory, setGameHistory] = useState<BoardState[]>(() =>
    createInitialGameHistory()
  );
  const [chatMessages, setChatMessages] = useState<Message[]>([]);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string>('Not connected');

  const [authUser, setAuthUser] = useState<AuthUser | null>(null);
  const [authBusy, setAuthBusy] = useState<boolean>(false);
  const [authError, setAuthError] = useState<string | null>(null);
  const [googleConfiguredOnServer, setGoogleConfiguredOnServer] = useState<boolean>(false);
  const [googleNonce, setGoogleNonce] = useState<string | null>(null);
  const [accountSummary, setAccountSummary] = useState<AccountSummary | null>(null);
  const [accountSummaryLoading, setAccountSummaryLoading] = useState<boolean>(false);

  const currentRoomRef = useRef<string | null>(null);
  const playerRoleRef = useRef<PlayerRole>(null);
  const authUserRef = useRef<AuthUser | null>(null);
  const pendingHistoryAppendRef = useRef<boolean>(false);
  const wasTerminalRef = useRef<boolean>(false);

  currentRoomRef.current = currentRoom;
  playerRoleRef.current = playerRole;
  authUserRef.current = authUser;

  const reconnect = useRoomReconnect(socket);

  const {
    clearReconnectTimeout,
    clearReconnectRetryTimer,
    clearReconnectFlags,
    setWasInRoom,
    wasInRoomRef,
    attemptRoomReconnect,
  } = reconnect;

  const requestAccountSummary = useCallback(
    (options?: FetchAccountSummaryOptions) => {
      if (!authUserRef.current && !options?.append) {
        // Still allow callers right after auth_state set authUserRef
      }
      pendingHistoryAppendRef.current = Boolean(options?.append);
      setAccountSummaryLoading(true);
      socket.emit('get_account_summary', {
        historyLimit: options?.limit ?? 20,
        historyOffset: options?.offset ?? 0,
      });
    },
    [socket]
  );

  const resetLobbyState = useCallback(() => {
    clearReconnectTimeout();
    clearReconnectRetryTimer();
    clearRoomSession();
    clearReconnectFlags();
    setWasInRoom(null);
    wasInRoomRef.current = null;
    wasTerminalRef.current = false;
    setCurrentRoom(null);
    setPlayerRole(null);
    setRoomStatus(null);
    setRoomPlayers(null);
    setGameMode('PVP');
    setAiDifficulty(null);
    setAiRole(null);
    setGameHistory(createInitialGameHistory());
    setChatMessages([]);
    setErrorMessage(null);
    if (authUserRef.current) {
      requestAccountSummary({ offset: 0, append: false });
    }
  }, [
    clearReconnectTimeout,
    clearReconnectRetryTimer,
    clearReconnectFlags,
    setWasInRoom,
    wasInRoomRef,
    requestAccountSummary,
  ]);

  useEffect(() => {
    socket.connect();

    const ctx: GameSessionSocketContext = {
      socket,
      refs: {
        currentRoomRef,
        playerRoleRef,
        authUserRef,
        pendingHistoryAppendRef,
        wasTerminalRef,
      },
      reconnect,
      setters: {
        setIsConnected,
        setCurrentRoom,
        setPlayerRole,
        setRoomStatus,
        setRoomPlayers,
        setGameMode,
        setAiDifficulty,
        setAiRole,
        setGameHistory,
        setChatMessages,
        setErrorMessage,
        setStatusMessage,
        setAuthUser,
        setAuthBusy,
        setAuthError,
        setGoogleConfiguredOnServer,
        setGoogleNonce,
        setAccountSummary,
        setAccountSummaryLoading,
      },
      resetLobbyState,
      requestAccountSummary,
    };

    const cleanupListeners = registerGameSessionSocketListeners(ctx);

    const cleanupStorage = subscribeAuthTokenStorageChange((newToken) => {
      if (currentRoomRef.current) {
        // Never disrupt an active game in another tab; auth will reconcile on next lobby return
        return;
      }
      if (!newToken) {
        if (authUserRef.current) {
          socket.emit('auth_logout', { type: 'CLIENT', message: 'sync_logout' });
        }
      } else {
        // Reconnect socket so Socket.IO handshake picks up the newly stored token
        socket.disconnect();
        socket.connect();
      }
    });

    if (import.meta.env.DEV) {
      window.__utttDevLogin = (payload) => {
        setAuthBusy(true);
        setAuthError(null);
        socket.emit('auth_dev_login', payload);
      };
    }

    return () => {
      cleanupListeners();
      cleanupStorage();
      if (import.meta.env.DEV) {
        delete window.__utttDevLogin;
      }
    };
  }, [
    socket,
    reconnect,
    resetLobbyState,
    requestAccountSummary,
    attemptRoomReconnect,
    clearReconnectTimeout,
    clearReconnectRetryTimer,
  ]);

  const signInWithGoogle = useCallback(
    (idToken: string) => {
      if (!idToken) {
        setAuthError('Google sign-in did not return a credential.');
        return;
      }
      setAuthBusy(true);
      setAuthError(null);
      socket.emit('auth_google', { idToken });
    },
    [socket]
  );

  const signOut = useCallback(() => {
    setAuthBusy(true);
    setAuthError(null);
    clearAuthSessionToken();
    try {
      googleLogout();
    } catch {
      // Ignore if GIS script is not loaded
    }
    socket.emit('auth_logout', { type: 'CLIENT', message: 'logout' });
  }, [socket]);

  const updateDisplayName = useCallback(
    (displayName: string) => {
      setAuthBusy(true);
      setAuthError(null);
      socket.emit('update_profile', { displayName });
    },
    [socket]
  );

  const fetchAccountSummary = useCallback(
    (options?: FetchAccountSummaryOptions) => {
      if (!authUserRef.current) return;
      requestAccountSummary(options);
    },
    [requestAccountSummary]
  );

  const dismissAuthError = useCallback(() => {
    setAuthError(null);
  }, []);

  const createRoom = useCallback(
    (payload: CreateRoomPayload) => {
      socket.emit('create_room', payload);
    },
    [socket]
  );

  const createAiRoom = useCallback(
    (payload: CreateAiRoomPayload) => {
      socket.emit('create_ai_room', payload);
    },
    [socket]
  );

  const joinRoom = useCallback(
    (payload: JoinRoomPayload) => {
      socket.emit('join_room', payload);
    },
    [socket]
  );

  const sendMessage = useCallback(
    (payload: SendMessagePayload) => {
      const trimmed = payload.message.trim().slice(0, 500);
      if (!trimmed) return;
      const sanitizedPayload: SendMessagePayload = {
        ...payload,
        message: trimmed,
      };
      socket.emit('send_message', sanitizedPayload);
      const user = authUserRef.current;
      const role = playerRoleRef.current;
      setChatMessages((prev) => [
        ...prev,
        {
          type: 'CLIENT',
          room: sanitizedPayload.room,
          message: trimmed,
          senderName: user ? user.displayName : 'You',
          senderRole: role,
          senderAvatarUrl: user ? user.avatarUrl : null,
          isSelf: true,
        },
      ]);
    },
    [socket]
  );

  const resetBoard = useCallback(() => {
    if (currentRoom) {
      socket.emit('reset_board', {
        type: 'CLIENT',
        room: currentRoom,
        message: 'Reset requested',
      });
    }
  }, [socket, currentRoom]);

  const setAlmostWon = useCallback(() => {
    if (!import.meta.env.DEV) return;
    if (currentRoom) {
      const payload: SetAlmostWonPayload = {
        type: 'CLIENT',
        room: currentRoom,
        message: 'Set almost won test state',
      };
      socket.emit('set_almost_won', payload);
    }
  }, [socket, currentRoom]);

  const leaveRoom = useCallback(() => {
    if (!currentRoom) return;
    const payload: LeaveRoomPayload = {
      type: 'CLIENT',
      room: currentRoom,
      message: 'leave',
    };
    socket.emit('leave_room', payload);
  }, [socket, currentRoom]);

  const dismissError = useCallback(() => {
    setErrorMessage(null);
  }, []);

  const isInGame = roomStatus === 'IN_PROGRESS';
  const latestBoard = gameHistory[gameHistory.length - 1];
  const gameIsTerminal =
    isInGame && latestBoard ? isGameTerminal(latestBoard) : false;

  return {
    isConnected,
    currentRoom,
    playerRole,
    roomStatus,
    roomPlayers,
    gameMode,
    aiDifficulty,
    aiRole,
    gameHistory,
    chatMessages,
    errorMessage,
    statusMessage,
    isInGame,
    gameIsTerminal,
    authUser,
    authBusy,
    authError,
    googleConfiguredOnServer,
    googleNonce,
    accountSummary,
    accountSummaryLoading,
    dismissError,
    dismissAuthError,
    signInWithGoogle,
    signOut,
    updateDisplayName,
    fetchAccountSummary,
    createRoom,
    createAiRoom,
    joinRoom,
    sendMessage,
    resetBoard,
    setAlmostWon,
    leaveRoom,
  };
}
