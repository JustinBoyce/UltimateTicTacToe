import AsyncStorage from '@react-native-async-storage/async-storage';
import type { AiDifficulty, GameMode, PlayerRole } from '../types';

const STORAGE_KEY = 'uttt_room_session_v1';

export interface RoomSession {
  roomId: string;
  playerRole: Exclude<PlayerRole, null>;
  playerToken: string;
  gameMode?: GameMode;
  aiDifficulty?: AiDifficulty | null;
  aiRole?: PlayerRole;
  serverUrl?: string;
}

let memoryCache: RoomSession | null = null;

export function getCachedRoomSession(): RoomSession | null {
  return memoryCache;
}

export async function loadRoomSession(): Promise<RoomSession | null> {
  if (memoryCache) {
    return memoryCache;
  }
  try {
    const raw = await AsyncStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<RoomSession>;
    if (
      parsed?.roomId &&
      (parsed.playerRole === 'X' || parsed.playerRole === 'O') &&
      parsed.playerToken
    ) {
      memoryCache = {
        roomId: parsed.roomId,
        playerRole: parsed.playerRole,
        playerToken: parsed.playerToken,
        ...(parsed.gameMode ? { gameMode: parsed.gameMode } : {}),
        ...(parsed.aiDifficulty !== undefined
          ? { aiDifficulty: parsed.aiDifficulty }
          : {}),
        ...(parsed.aiRole !== undefined ? { aiRole: parsed.aiRole } : {}),
        ...(parsed.serverUrl ? { serverUrl: parsed.serverUrl } : {}),
      };
      return memoryCache;
    }
    return null;
  } catch {
    return null;
  }
}

export async function saveRoomSession(
  roomId: string,
  playerRole: PlayerRole,
  playerToken: string,
  meta?: {
    gameMode?: GameMode;
    aiDifficulty?: AiDifficulty | null;
    aiRole?: PlayerRole;
    serverUrl?: string;
  }
): Promise<void> {
  if (!playerRole || !playerToken) return;
  const session: RoomSession = {
    roomId,
    playerRole,
    playerToken,
    ...(meta?.gameMode ? { gameMode: meta.gameMode } : {}),
    ...(meta?.aiDifficulty !== undefined
      ? { aiDifficulty: meta.aiDifficulty }
      : {}),
    ...(meta?.aiRole !== undefined ? { aiRole: meta.aiRole } : {}),
    ...(meta?.serverUrl ? { serverUrl: meta.serverUrl } : {}),
  };
  memoryCache = session;
  try {
    await AsyncStorage.setItem(STORAGE_KEY, JSON.stringify(session));
  } catch {
    // Keep in-memory session even if disk persistence fails
  }
}

export async function clearRoomSession(): Promise<void> {
  memoryCache = null;
  try {
    await AsyncStorage.removeItem(STORAGE_KEY);
  } catch {
    // Ignore storage errors on clear
  }
}
