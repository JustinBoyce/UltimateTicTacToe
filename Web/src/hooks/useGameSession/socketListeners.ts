import {
  saveRoomSession,
  loadRoomSession,
  clearRoomSession,
} from '../../utils/roomSession';
import {
  materializeStateHistory,
  type ReplayCache,
} from '../../game/stateReplay';
import type {
  RoomMessage,
  StateMessage,
  Message,
  RoomClosedMessage,
} from '../../types';
import type { GameSessionSocketContext } from './types';

const SOCKET_EVENTS = [
  'connect',
  'disconnect',
  'player_joined',
  'game_started',
  'player_disconnected',
  'player_reconnected',
  'room_timeout',
  'room_closed',
  'state_update',
  'get_message',
  'error',
] as const;

export function registerGameSessionSocketListeners(
  ctx: GameSessionSocketContext
): () => void {
  const { socket, refs, reconnect, setters, resetLobbyState } = ctx;
  const { currentRoomRef, playerRoleRef } = refs;
  const {
    wasInRoomRef,
    pendingSelfReconnectRef,
    reconnectRetryRef,
    reconnectRetryTimerRef,
    setWasInRoom,
    clearReconnectTimeout,
    clearReconnectRetryTimer,
    attemptRoomReconnect,
    setOpponentDisconnectTimer,
  } = reconnect;
  const {
    setIsConnected,
    setCurrentRoom,
    setPlayerRole,
    setRoomStatus,
    setGameMode,
    setAiDifficulty,
    setAiRole,
    setGameHistory,
    setChatMessages,
    setErrorMessage,
    setStatusMessage,
  } = setters;

  let replayCache: ReplayCache | null = null;

  const applyRoomModeMeta = (data: RoomMessage) => {
    const mode = data.gameMode ?? 'PVP';
    setGameMode(mode);
    setAiDifficulty(mode === 'AI' ? (data.aiDifficulty ?? null) : null);
    setAiRole(mode === 'AI' ? (data.aiRole ?? null) : null);
    return {
      gameMode: mode,
      aiDifficulty: mode === 'AI' ? (data.aiDifficulty ?? null) : null,
      aiRole: mode === 'AI' ? (data.aiRole ?? null) : null,
    };
  };

  const tryReconnectOnConnect = () => {
    const roomFromDisconnect = wasInRoomRef.current;
    if (roomFromDisconnect) {
      attemptRoomReconnect(roomFromDisconnect);
      return;
    }
    const stored = loadRoomSession();
    if (stored) {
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
    setStatusMessage('Connected');
    console.log('Connected:', socket.id);
    tryReconnectOnConnect();
  });

  socket.on('disconnect', () => {
    setIsConnected(false);
    setStatusMessage('Disconnected');
    const room = currentRoomRef.current;
    if (room) {
      setWasInRoom(room);
      wasInRoomRef.current = room;
    }
  });

  socket.on('player_joined', (data: RoomMessage) => {
    replayCache = null;
    const room = data.room || null;
    const role = data.playerRole || null;
    const aiMeta = applyRoomModeMeta(data);
    setCurrentRoom(room);
    setPlayerRole(role);
    setRoomStatus(data.roomStatus);
    setStatusMessage(aiMeta.gameMode === 'AI' ? 'Game started vs Computer' : 'Joined room');
    setErrorMessage(null);
    setWasInRoom(null);
    wasInRoomRef.current = null;
    reconnect.clearReconnectFlags();
    clearReconnectRetryTimer();
    if (room && role && data.playerToken) {
      saveRoomSession(room, role, data.playerToken, aiMeta);
    }
  });

  socket.on('game_started', (data: RoomMessage) => {
    const aiMeta = applyRoomModeMeta(data);
    setRoomStatus(data.roomStatus);
    setStatusMessage(aiMeta.gameMode === 'AI' ? 'Game started vs Computer!' : 'Game started!');
    setErrorMessage(null);
    const room = data.room || currentRoomRef.current;
    const role = data.playerRole || playerRoleRef.current;
    const token = data.playerToken ?? loadRoomSession()?.playerToken;
    if (room && role && token) {
      saveRoomSession(room, role, token, aiMeta);
    }
  });

  socket.on('player_disconnected', (data: RoomMessage) => {
    setRoomStatus(data.roomStatus);
    setStatusMessage('Opponent disconnected. Waiting for reconnection...');
    setOpponentDisconnectTimer(() => {
      setStatusMessage('Opponent did not reconnect in time.');
    });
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
    setWasInRoom(null);
    wasInRoomRef.current = null;
    clearReconnectTimeout();
    reconnect.clearReconnectFlags();
    clearReconnectRetryTimer();
    if (wasSelfReconnect) {
      setStatusMessage('You reconnected! Game resumed.');
    } else {
      setStatusMessage('Opponent reconnected! Game resumed.');
    }
    const token = data.playerToken ?? loadRoomSession()?.playerToken;
    if (room && role && token) {
      saveRoomSession(room, role, token, aiMeta);
    }
  });

  socket.on('room_timeout', (data: RoomMessage) => {
    replayCache = null;
    setRoomStatus(data.roomStatus);
    setStatusMessage('Opponent did not reconnect. Room closed.');
    resetLobbyState();
  });

  socket.on('room_closed', (data: RoomClosedMessage) => {
    replayCache = null;
    setStatusMessage(data.message);
    resetLobbyState();
  });

  socket.on('state_update', (data: StateMessage) => {
    const resolved = materializeStateHistory(data?.state, replayCache);
    if (resolved) {
      replayCache = resolved.cache;
      setGameHistory(resolved.history);
    }
  });

  socket.on('get_message', (data: Message) => {
    setChatMessages((prev) => [...prev, data]);
  });

  socket.on('error', (data: Message) => {
    setErrorMessage(data.message);
    console.error('Socket error:', data.message);

    if (!pendingSelfReconnectRef.current) return;

    const roomId =
      currentRoomRef.current ??
      wasInRoomRef.current ??
      loadRoomSession()?.roomId;

    const stored = loadRoomSession();
    if (reconnectRetryRef.current < 2 && roomId && stored?.playerToken) {
      reconnectRetryRef.current += 1;
      clearReconnectRetryTimer();
      reconnectRetryTimerRef.current = window.setTimeout(() => {
        attemptRoomReconnect(roomId, stored.playerToken);
      }, 1000);
      return;
    }

    pendingSelfReconnectRef.current = false;
    reconnectRetryRef.current = 0;
    clearReconnectRetryTimer();

    const msg = data.message.toLowerCase();
    if (
      msg.includes('reconnect') ||
      msg.includes('not exist') ||
      msg.includes('not in a room')
    ) {
      clearRoomSession();
      replayCache = null;
      setWasInRoom(null);
      wasInRoomRef.current = null;
      resetLobbyState();
    }
  });

  return () => {
    for (const event of SOCKET_EVENTS) {
      socket.off(event);
    }
    clearReconnectTimeout();
    clearReconnectRetryTimer();
  };
}
