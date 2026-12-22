import { io, type Socket } from 'socket.io-client';

export function createGameSocket(serverUrl: string): Socket {
  return io(serverUrl, {
    autoConnect: false,
    reconnection: true,
    reconnectionAttempts: Infinity,
    reconnectionDelay: 1000,
    reconnectionDelayMax: 5000,
    timeout: 15000,
  });
}
