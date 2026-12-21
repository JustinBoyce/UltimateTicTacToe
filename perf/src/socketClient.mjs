import { performance } from 'node:perf_hooks';
import { io } from 'socket.io-client';

const TRACKED_EVENTS = [
  'player_joined',
  'game_started',
  'state_update',
  'player_disconnected',
  'player_reconnected',
  'room_closed',
  'room_timeout',
  'get_message',
  'error',
];

function estimateBytes(payload) {
  try {
    return Buffer.byteLength(JSON.stringify(payload ?? null), 'utf8');
  } catch {
    return 0;
  }
}

/**
 * Buffered Socket.IO client tailored to UTTT's event protocol.
 * Buffers every inbound server event with its arrival timestamp so fast sequential
 * emissions (e.g., game_started + state_update + player_joined) are never missed.
 */
export class UtttSocketClient {
  constructor({ socketUrl, origin, transport = 'default', timeoutMs = 15000, label = 'client' }) {
    this.socketUrl = socketUrl;
    this.origin = origin;
    this.transport = transport;
    this.timeoutMs = timeoutMs;
    this.label = label;
    this.socket = null;
    this.queues = new Map();
    this.waiters = new Map();
    this.connectedAt = null;
    this.connectLatencyMs = null;
    this.initialTransport = null;
    this.upgradedTransport = null;
  }

  async connect() {
    const startedAt = performance.now();
    const opts = {
      autoConnect: false,
      reconnection: false,
      timeout: this.timeoutMs,
      extraHeaders: this.origin ? { Origin: this.origin } : {},
    };
    if (this.transport === 'websocket') {
      opts.transports = ['websocket'];
    }

    const socket = io(this.socketUrl, opts);
    this.socket = socket;

    for (const eventName of TRACKED_EVENTS) {
      socket.on(eventName, (payload) => {
        this._enqueue(eventName, {
          event: eventName,
          data: payload,
          receivedAt: performance.now(),
          bytes: estimateBytes(payload),
        });
      });
    }

    await new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        cleanup();
        reject(new Error(`[${this.label}] Socket connect timed out after ${this.timeoutMs}ms`));
      }, this.timeoutMs);

      const onConnect = () => {
        cleanup();
        this.connectedAt = performance.now();
        this.connectLatencyMs = this.connectedAt - startedAt;
        this.initialTransport = socket.io?.engine?.transport?.name ?? null;
        socket.io?.engine?.on?.('upgrade', (t) => {
          this.upgradedTransport = t?.name ?? null;
        });
        resolve();
      };

      const onError = (err) => {
        cleanup();
        reject(new Error(`[${this.label}] Socket connect_error: ${err?.message ?? err}`));
      };

      const cleanup = () => {
        clearTimeout(timer);
        socket.off('connect', onConnect);
        socket.off('connect_error', onError);
      };

      socket.once('connect', onConnect);
      socket.once('connect_error', onError);
      socket.connect();
    });

    return {
      connectLatencyMs: this.connectLatencyMs,
      transport: this.initialTransport,
    };
  }

  emit(eventName, payload) {
    if (!this.socket || !this.socket.connected) {
      throw new Error(`[${this.label}] Cannot emit "${eventName}": socket is not connected`);
    }
    const sentAt = performance.now();
    this.socket.emit(eventName, payload);
    return sentAt;
  }

  /**
   * Waits for the next buffered or incoming event matching predicate.
   * Also fails fast if a server `error` event arrives unless failOnServerError is false.
   */
  waitFor(eventName, { predicate = () => true, timeoutMs = this.timeoutMs, failOnServerError = true } = {}) {
    const queue = this.queues.get(eventName);
    if (queue && queue.length > 0) {
      const idx = queue.findIndex((item) => predicate(item.data, item));
      if (idx !== -1) {
        const [matched] = queue.splice(idx, 1);
        return Promise.resolve(matched);
      }
    }

    if (failOnServerError && eventName !== 'error') {
      const errQueue = this.queues.get('error');
      if (errQueue && errQueue.length > 0) {
        const errEntry = errQueue.shift();
        return Promise.reject(
          new Error(`[${this.label}] Server error while waiting for "${eventName}": ${errEntry.data?.message ?? JSON.stringify(errEntry.data)}`)
        );
      }
    }

    return new Promise((resolve, reject) => {
      const waiter = {
        eventName,
        predicate,
        resolve: null,
        reject: null,
        timer: null,
        errorWaiter: null,
      };

      const cleanup = () => {
        clearTimeout(waiter.timer);
        this._removeWaiter(eventName, waiter);
        if (waiter.errorWaiter) {
          this._removeWaiter('error', waiter.errorWaiter);
        }
      };

      waiter.resolve = (entry) => {
        cleanup();
        resolve(entry);
      };

      waiter.reject = (err) => {
        cleanup();
        reject(err);
      };

      waiter.timer = setTimeout(() => {
        waiter.reject(
          new Error(`[${this.label}] Timed out after ${timeoutMs}ms waiting for "${eventName}"`)
        );
      }, timeoutMs);

      this._addWaiter(eventName, waiter);

      if (failOnServerError && eventName !== 'error') {
        const errorWaiter = {
          eventName: 'error',
          predicate: () => true,
          resolve: (errEntry) => {
            waiter.reject(
              new Error(
                `[${this.label}] Server error while waiting for "${eventName}": ${errEntry.data?.message ?? JSON.stringify(errEntry.data)}`
              )
            );
          },
          reject: () => {},
        };
        waiter.errorWaiter = errorWaiter;
        this._addWaiter('error', errorWaiter);
      }
    });
  }

  drain(eventName) {
    if (eventName) {
      this.queues.delete(eventName);
      return;
    }
    this.queues.clear();
  }

  disconnect() {
    if (this.socket) {
      try {
        this.socket.removeAllListeners();
        this.socket.disconnect();
        this.socket.close();
        this.socket.io?.engine?.close?.();
      } catch {
        // Ignore teardown errors
      }
      this.socket = null;
    }
    for (const waiterList of this.waiters.values()) {
      for (const waiter of waiterList) {
        clearTimeout(waiter.timer);
      }
    }
    this.waiters.clear();
  }

  _enqueue(eventName, entry) {
    const waiters = this.waiters.get(eventName);
    if (waiters && waiters.length > 0) {
      for (let i = 0; i < waiters.length; i += 1) {
        const waiter = waiters[i];
        if (waiter.predicate(entry.data, entry)) {
          waiters.splice(i, 1);
          waiter.resolve(entry);
          return;
        }
      }
    }

    let queue = this.queues.get(eventName);
    if (!queue) {
      queue = [];
      this.queues.set(eventName, queue);
    }
    queue.push(entry);
  }

  _addWaiter(eventName, waiter) {
    let list = this.waiters.get(eventName);
    if (!list) {
      list = [];
      this.waiters.set(eventName, list);
    }
    list.push(waiter);
  }

  _removeWaiter(eventName, waiter) {
    const list = this.waiters.get(eventName);
    if (!list) return;
    const idx = list.indexOf(waiter);
    if (idx !== -1) list.splice(idx, 1);
  }
}

export async function safeLeaveAndDisconnect(client, roomId, timeoutMs = 4000) {
  if (!client) return;
  try {
    if (client.socket?.connected && roomId) {
      client.emit('leave_room', {
        type: 'CLIENT',
        room: roomId,
        message: 'perf teardown',
      });
      await client.waitFor('room_closed', { timeoutMs, failOnServerError: false }).catch(() => {});
    }
  } finally {
    client.disconnect();
  }
}
