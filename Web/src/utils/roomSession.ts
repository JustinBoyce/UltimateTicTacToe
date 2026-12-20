import type { AiDifficulty, GameMode, PlayerRole } from '../types';

const STORAGE_KEY = 'uttt_room_session';

export interface RoomSession {
  roomId: string;
  playerRole: PlayerRole;
  playerToken: string;
  gameMode?: GameMode;
  aiDifficulty?: AiDifficulty | null;
  aiRole?: PlayerRole;
}

export function saveRoomSession(
  roomId: string,
  playerRole: PlayerRole,
  playerToken: string,
  aiMeta?: {
    gameMode?: GameMode;
    aiDifficulty?: AiDifficulty | null;
    aiRole?: PlayerRole;
  },
): void {
  if (!playerRole || !playerToken) return;
  const session: RoomSession = {
    roomId,
    playerRole,
    playerToken,
    ...(aiMeta?.gameMode ? { gameMode: aiMeta.gameMode } : {}),
    ...(aiMeta?.aiDifficulty !== undefined ? { aiDifficulty: aiMeta.aiDifficulty } : {}),
    ...(aiMeta?.aiRole !== undefined ? { aiRole: aiMeta.aiRole } : {}),
  };
  sessionStorage.setItem(STORAGE_KEY, JSON.stringify(session));
}

export function loadRoomSession(): RoomSession | null {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as RoomSession;
    if (
      parsed?.roomId &&
      (parsed.playerRole === 'X' || parsed.playerRole === 'O') &&
      parsed.playerToken
    ) {
      return parsed;
    }
    return null;
  } catch {
    return null;
  }
}

export function clearRoomSession(): void {
  sessionStorage.removeItem(STORAGE_KEY);
}
