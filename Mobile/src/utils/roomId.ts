export const ROOM_ID_LENGTH = 6;

export function normalizeRoomId(input: string): string {
  return input.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
}

export function isValidRoomId(input: string): boolean {
  const normalized = normalizeRoomId(input);
  if (normalized.length !== ROOM_ID_LENGTH) {
    return false;
  }
  return /^[A-Z0-9]+$/.test(normalized);
}

export function formatRoomIdForDisplay(roomId: string): string {
  const normalized = normalizeRoomId(roomId);
  if (normalized.length === 6) {
    return `${normalized.slice(0, 3)} ${normalized.slice(3)}`;
  }
  return normalized;
}
