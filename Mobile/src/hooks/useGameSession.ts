import { useEffect, useState, useCallback, useRef } from 'react';
import { AppState, type AppStateStatus } from 'react-native';
import type { Socket } from 'socket.io-client';
import {
  getDefaultSocketUrl,
  resolveActiveSocketUrl,
  saveCustomSocketUrl,
} from '../config/serverConfig';
import { createGameSocket } from '../service/socket';
import { isGameTerminal, calculateMetaWinner } from '../game/gameUtils';
import { createInitialGameHistory } from '../game/initialGameState';
import {
  materializeStateHistory,
  type ReplayCache,
} from '../game/stateReplay';
import {
  clearRoomSession,
  getCachedRoomSession,
  loadRoomSession,
  saveRoomSession,
} from '../utils/roomSession';
import { hapticError, hapticSuccess, hapticWarning } from '../utils/haptics';
import type {
  AiDifficulty,
  BoardState,
  ChatEntry,
  CreateAiRoomPayload,
  CreateRoomPayload,
  GameMode,
  JoinRoomPayload,
  LeaveRoomPayload,
  Message,
  MoveMadePayload,
  PlayerRole,
  RoomClosedMessage,
  RoomMessage,
  RoomStatus,
  StateMessage,
} from '../types';

export interface UseGameSessionResult {
  serverUrl: string;
  isCustomServer: boolean;
  isConnected: boolean;
  isConnecting: boolean;
  currentRoom: string | null;
  playerRole: PlayerRole;
  roomStatus: RoomStatus | null;
  gameMode: GameMode;
  aiDifficulty: AiDifficulty | null;
  aiRole: PlayerRole;
  gameHistory: BoardState[];
  chatMessages: ChatEntry[];
  unreadChatCount: number;
  errorMessage: string | null;
  statusMessage: string;
  isInGame: boolean;
  gameIsTerminal: boolean;
  dismissError: () => void;
  markChatRead: () => void;
  setChatOpenState: (open: boolean) => void;
  createRoom: (payload?: Partial<CreateRoomPayload>) => void;
  createAiRoom: (payload: CreateAiRoomPayload) => void;
  joinRoom: (payload: JoinRoomPayload) => void;
  makeMove: (squareIndex: number, boardIndex: number) => void;
  sendMessage: (text: string) => void;
  resetBoard: () => void;
  leaveRoom: () => void;
  updateServerUrl: (customUrl: string | null) => Promise<void>;
  reconnectSocket: () => void;
}

export function useGameSession(): UseGameSessionResult {
  const [serverUrl, setServerUrl] = useState<string>(() =>
    getDefaultSocketUrl()
  );
  const [isCustomServer, setIsCustomServer] = useState<boolean>(false);
  const [serverReady, setServerReady] = useState<boolean>(false);

  const [isConnected, setIsConnected] = useState<boolean>(false);
  const [isConnecting, setIsConnecting] = useState<boolean>(true);
  const [currentRoom, setCurrentRoom] = useState<string | null>(null);
  const [playerRole, setPlayerRole] = useState<PlayerRole>(null);
  const [roomStatus, setRoomStatus] = useState<RoomStatus | null>(null);
  const [gameMode, setGameMode] = useState<GameMode>('PVP');
  const [aiDifficulty, setAiDifficulty] = useState<AiDifficulty | null>(null);
  const [aiRole, setAiRole] = useState<PlayerRole>(null);
  const [gameHistory, setGameHistory] = useState<BoardState[]>(() =>
    createInitialGameHistory()
  );
  const [chatMessages, setChatMessages] = useState<ChatEntry[]>([]);
  const [unreadChatCount, setUnreadChatCount] = useState<number>(0);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string>('Connecting...');

  const socketRef = useRef<Socket | null>(null);
  const currentRoomRef = useRef<string | null>(null);
  const playerRoleRef = useRef<PlayerRole>(null);
  const serverUrlRef = useRef<string>(serverUrl);
  const wasInRoomRef = useRef<string | null>(null);
  const pendingSelfReconnectRef = useRef<boolean>(false);
  const reconnectRetryRef = useRef<number>(0);
  const reconnectRetryTimerRef = useRef<ReturnType<typeof setTimeout> | null>(
    null
  );
  const opponentDisconnectTimerRef = useRef<ReturnType<
    typeof setTimeout
  > | null>(null);
  const replayCacheRef = useRef<ReplayCache | null>(null);
  const isChatOpenRef = useRef<boolean>(false);
  const prevTerminalRef = useRef<boolean>(false);

  currentRoomRef.current = currentRoom;
  playerRoleRef.current = playerRole;
  serverUrlRef.current = serverUrl;

  const clearOpponentTimer = useCallback(() => {
    if (opponentDisconnectTimerRef.current) {
      clearTimeout(opponentDisconnectTimerRef.current);
      opponentDisconnectTimerRef.current = null;
    }
  }, []);

  const clearRetryTimer = useCallback(() => {
    if (reconnectRetryTimerRef.current) {
      clearTimeout(reconnectRetryTimerRef.current);
      reconnectRetryTimerRef.current = null;
    }
  }, []);

  const resetLobbyState = useCallback(() => {
    clearOpponentTimer();
    clearRetryTimer();
    void clearRoomSession();
    pendingSelfReconnectRef.current = false;
    reconnectRetryRef.current = 0;
    wasInRoomRef.current = null;
    replayCacheRef.current = null;
    prevTerminalRef.current = false;
    setCurrentRoom(null);
    setPlayerRole(null);
    setRoomStatus(null);
    setGameMode('PVP');
    setAiDifficulty(null);
    setAiRole(null);
    setGameHistory(createInitialGameHistory());
    setChatMessages([]);
    setUnreadChatCount(0);
    setErrorMessage(null);
  }, [clearOpponentTimer, clearRetryTimer]);

  // Load saved custom server URL on boot
  useEffect(() => {
    let active = true;
    resolveActiveSocketUrl().then((resolved) => {
      if (!active) return;
      setServerUrl(resolved.url);
      setIsCustomServer(resolved.isCustom);
      setServerReady(true);
    });
    return () => {
      active = false;
    };
  }, []);

  // Manage Socket.IO connection lifecycle for the active serverUrl
  useEffect(() => {
    if (!serverReady) return;

    const socket = createGameSocket(serverUrl);
    socketRef.current = socket;
    setIsConnected(false);
    setIsConnecting(true);
    setStatusMessage('Connecting...');

    const attemptRoomReconnect = (roomId: string, tokenOverride?: string) => {
      const token = tokenOverride ?? getCachedRoomSession()?.playerToken;
      if (!token) {
        pendingSelfReconnectRef.current = false;
        return;
      }
      pendingSelfReconnectRef.current = true;
      socket.emit('reconnect_to_room', {
        type: 'CLIENT',
        room: roomId,
        playerToken: token,
        message: 'Reconnecting',
      });
    };

    const applyRoomModeMeta = (data: RoomMessage) => {
      const mode: GameMode = data.gameMode ?? 'PVP';
      const nextDiff = mode === 'AI' ? (data.aiDifficulty ?? null) : null;
      const nextAiRole = mode === 'AI' ? (data.aiRole ?? null) : null;
      setGameMode(mode);
      setAiDifficulty(nextDiff);
      setAiRole(nextAiRole);
      return {
        gameMode: mode,
        aiDifficulty: nextDiff,
        aiRole: nextAiRole,
        serverUrl: serverUrlRef.current,
      };
    };

    const tryReconnectOnConnect = async () => {
      const roomFromDisconnect = wasInRoomRef.current;
      if (roomFromDisconnect) {
        const stored = await loadRoomSession();
        attemptRoomReconnect(roomFromDisconnect, stored?.playerToken);
        return;
      }
      const stored = await loadRoomSession();
      if (
        stored &&
        (!stored.serverUrl || stored.serverUrl === serverUrlRef.current)
      ) {
        setCurrentRoom(stored.roomId);
        setPlayerRole(stored.playerRole);
        if (stored.gameMode === 'AI') {
          setGameMode('AI');
          setAiDifficulty(stored.aiDifficulty ?? null);
          setAiRole(stored.aiRole ?? null);
        }
        attemptRoomReconnect(stored.roomId, stored.playerToken);
      }
    };

    socket.on('connect', () => {
      setIsConnected(true);
      setIsConnecting(false);
      setStatusMessage('Connected');
      setErrorMessage(null);
      void tryReconnectOnConnect();
    });

    socket.on('connect_error', () => {
      setIsConnected(false);
      setIsConnecting(true);
      setStatusMessage('Unable to reach server — retrying...');
    });

    socket.on('disconnect', () => {
      setIsConnected(false);
      setIsConnecting(true);
      setStatusMessage('Disconnected — reconnecting...');
      const room = currentRoomRef.current;
      if (room) {
        wasInRoomRef.current = room;
      }
    });

    socket.on('player_joined', (data: RoomMessage) => {
      replayCacheRef.current = null;
      prevTerminalRef.current = false;
      const room = data.room || null;
      const role = data.playerRole || null;
      const aiMeta = applyRoomModeMeta(data);
      setCurrentRoom(room);
      setPlayerRole(role);
      setRoomStatus(data.roomStatus);
      setStatusMessage(
        aiMeta.gameMode === 'AI'
          ? 'Game started vs Computer'
          : data.roomStatus === 'WAITING_FOR_PLAYER'
            ? 'Waiting for opponent to join'
            : 'Joined room'
      );
      setErrorMessage(null);
      wasInRoomRef.current = null;
      pendingSelfReconnectRef.current = false;
      reconnectRetryRef.current = 0;
      clearRetryTimer();
      if (room && role && data.playerToken) {
        void saveRoomSession(room, role, data.playerToken, aiMeta);
      }
    });

    socket.on('game_started', (data: RoomMessage) => {
      const aiMeta = applyRoomModeMeta(data);
      setRoomStatus(data.roomStatus);
      setStatusMessage(
        aiMeta.gameMode === 'AI'
          ? 'Game started vs Computer'
          : 'Opponent joined — game on!'
      );
      setErrorMessage(null);
      hapticSuccess();
      const room = data.room || currentRoomRef.current;
      const role = data.playerRole || playerRoleRef.current;
      const token = data.playerToken ?? getCachedRoomSession()?.playerToken;
      if (room && role && token) {
        void saveRoomSession(room, role, token, aiMeta);
      }
    });

    socket.on('player_disconnected', (data: RoomMessage) => {
      setRoomStatus(data.roomStatus);
      setStatusMessage('Opponent disconnected. Waiting up to 60s...');
      hapticWarning();
      clearOpponentTimer();
      opponentDisconnectTimerRef.current = setTimeout(() => {
        setStatusMessage('Opponent did not reconnect in time.');
      }, 60000);
    });

    socket.on('player_reconnected', (data: RoomMessage) => {
      const aiMeta = applyRoomModeMeta(data);
      const wasSelfReconnect =
        pendingSelfReconnectRef.current || aiMeta.gameMode === 'AI';
      setRoomStatus(data.roomStatus);
      const room = data.room || null;
      const role = data.playerRole || null;
      setCurrentRoom(room);
      setPlayerRole(role);
      wasInRoomRef.current = null;
      clearOpponentTimer();
      pendingSelfReconnectRef.current = false;
      reconnectRetryRef.current = 0;
      clearRetryTimer();
      setStatusMessage(
        wasSelfReconnect
          ? 'Reconnected — game resumed'
          : 'Opponent reconnected — game resumed'
      );
      hapticSuccess();
      const token = data.playerToken ?? getCachedRoomSession()?.playerToken;
      if (room && role && token) {
        void saveRoomSession(room, role, token, aiMeta);
      }
    });

    socket.on('room_timeout', (data: RoomMessage) => {
      replayCacheRef.current = null;
      setRoomStatus(data.roomStatus);
      setStatusMessage('Opponent timed out. Room closed.');
      hapticWarning();
      resetLobbyState();
    });

    socket.on('room_closed', (data: RoomClosedMessage) => {
      replayCacheRef.current = null;
      setStatusMessage(data.message || 'Room closed');
      resetLobbyState();
    });

    socket.on('state_update', (data: StateMessage) => {
      const resolved = materializeStateHistory(
        data?.state,
        replayCacheRef.current
      );
      if (resolved) {
        replayCacheRef.current = resolved.cache;
        setGameHistory(resolved.history);

        const latest = resolved.history[resolved.history.length - 1];
        const nowTerminal = latest ? isGameTerminal(latest) : false;
        if (nowTerminal && !prevTerminalRef.current) {
          const winner = calculateMetaWinner(latest.bigSquares);
          if (winner && winner === playerRoleRef.current) {
            hapticSuccess();
          } else {
            hapticWarning();
          }
        }
        prevTerminalRef.current = nowTerminal;
      }
    });

    socket.on('get_message', (data: Message) => {
      const text = data?.message?.trim();
      if (!text) return;
      const entry: ChatEntry = {
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        text,
        sender: 'opponent',
        timestamp: Date.now(),
      };
      setChatMessages((prev) => [...prev, entry]);
      if (!isChatOpenRef.current) {
        setUnreadChatCount((prev) => prev + 1);
      }
    });

    socket.on('error', (data: Message) => {
      const errText = data?.message || 'An unexpected server error occurred.';
      setErrorMessage(errText);
      hapticError();

      if (!pendingSelfReconnectRef.current) return;

      const roomId =
        currentRoomRef.current ??
        wasInRoomRef.current ??
        getCachedRoomSession()?.roomId;

      const stored = getCachedRoomSession();
      if (reconnectRetryRef.current < 2 && roomId && stored?.playerToken) {
        reconnectRetryRef.current += 1;
        clearRetryTimer();
        reconnectRetryTimerRef.current = setTimeout(() => {
          attemptRoomReconnect(roomId, stored.playerToken);
        }, 1000);
        return;
      }

      pendingSelfReconnectRef.current = false;
      reconnectRetryRef.current = 0;
      clearRetryTimer();

      const lower = errText.toLowerCase();
      if (
        lower.includes('reconnect') ||
        lower.includes('not exist') ||
        lower.includes('not in a room')
      ) {
        void clearRoomSession();
        replayCacheRef.current = null;
        wasInRoomRef.current = null;
        resetLobbyState();
      }
    });

    socket.connect();

    // Reconnect immediately when returning to the app from background (e.g. after sharing room code via iMessage)
    const appStateSub = AppState.addEventListener(
      'change',
      (nextState: AppStateStatus) => {
        if (nextState === 'active' && !socket.connected) {
          setIsConnecting(true);
          setStatusMessage('Reconnecting...');
          socket.connect();
        }
      }
    );

    return () => {
      appStateSub.remove();
      clearOpponentTimer();
      clearRetryTimer();
      socket.removeAllListeners();
      socket.disconnect();
      if (socketRef.current === socket) {
        socketRef.current = null;
      }
    };
  }, [
    serverReady,
    serverUrl,
    clearOpponentTimer,
    clearRetryTimer,
    resetLobbyState,
  ]);

  const createRoom = useCallback((payload?: Partial<CreateRoomPayload>) => {
    setErrorMessage(null);
    socketRef.current?.emit('create_room', {
      type: 'CLIENT',
      message: payload?.message ?? 'Creating room',
    });
  }, []);

  const createAiRoom = useCallback((payload: CreateAiRoomPayload) => {
    setErrorMessage(null);
    socketRef.current?.emit('create_ai_room', payload);
  }, []);

  const joinRoom = useCallback((payload: JoinRoomPayload) => {
    setErrorMessage(null);
    socketRef.current?.emit('join_room', payload);
  }, []);

  const makeMove = useCallback((squareIndex: number, boardIndex: number) => {
    const room = currentRoomRef.current;
    if (!room) return;
    const payload: MoveMadePayload = {
      type: 'CLIENT',
      room,
      i: squareIndex,
      j: boardIndex,
    };
    socketRef.current?.emit('move_made', payload);
  }, []);

  const sendMessage = useCallback((text: string) => {
    const room = currentRoomRef.current;
    const trimmed = text.trim().slice(0, 500);
    if (!room || !trimmed) return;
    socketRef.current?.emit('send_message', {
      type: 'CLIENT',
      room,
      message: trimmed,
    });
    // Server relays chat only to the other player; append our own sent message locally.
    const entry: ChatEntry = {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      text: trimmed,
      sender: 'me',
      timestamp: Date.now(),
    };
    setChatMessages((prev) => [...prev, entry]);
  }, []);

  const resetBoard = useCallback(() => {
    const room = currentRoomRef.current;
    if (!room) return;
    prevTerminalRef.current = false;
    socketRef.current?.emit('reset_board', {
      type: 'CLIENT',
      room,
      message: 'Reset requested',
    });
  }, []);

  const leaveRoom = useCallback(() => {
    const room = currentRoomRef.current;
    if (!room) return;
    const payload: LeaveRoomPayload = {
      type: 'CLIENT',
      room,
      message: 'leave',
    };
    socketRef.current?.emit('leave_room', payload);
  }, []);

  const updateServerUrl = useCallback(
    async (customUrl: string | null) => {
      if (currentRoomRef.current && socketRef.current?.connected) {
        socketRef.current.emit('leave_room', {
          type: 'CLIENT',
          room: currentRoomRef.current,
          message: 'leave',
        });
      }
      resetLobbyState();
      await saveCustomSocketUrl(customUrl);
      const resolved = await resolveActiveSocketUrl();
      setServerUrl(resolved.url);
      setIsCustomServer(resolved.isCustom);
    },
    [resetLobbyState]
  );

  const reconnectSocket = useCallback(() => {
    const socket = socketRef.current;
    if (!socket) return;
    setIsConnecting(true);
    setStatusMessage('Reconnecting...');
    if (socket.connected) {
      socket.disconnect();
    }
    socket.connect();
  }, []);

  const dismissError = useCallback(() => {
    setErrorMessage(null);
  }, []);

  const markChatRead = useCallback(() => {
    setUnreadChatCount(0);
  }, []);

  const setChatOpenState = useCallback((open: boolean) => {
    isChatOpenRef.current = open;
    if (open) {
      setUnreadChatCount(0);
    }
  }, []);

  const isInGame =
    roomStatus === 'IN_PROGRESS' || roomStatus === 'WAITING_RECONNECT';
  const latestBoard = gameHistory[gameHistory.length - 1];
  const gameIsTerminal =
    isInGame && latestBoard ? isGameTerminal(latestBoard) : false;

  return {
    serverUrl,
    isCustomServer,
    isConnected,
    isConnecting,
    currentRoom,
    playerRole,
    roomStatus,
    gameMode,
    aiDifficulty,
    aiRole,
    gameHistory,
    chatMessages,
    unreadChatCount,
    errorMessage,
    statusMessage,
    isInGame,
    gameIsTerminal,
    dismissError,
    markChatRead,
    setChatOpenState,
    createRoom,
    createAiRoom,
    joinRoom,
    makeMove,
    sendMessage,
    resetBoard,
    leaveRoom,
    updateServerUrl,
    reconnectSocket,
  };
}
