import { performance } from 'node:perf_hooks';
import { MetricsCollector } from '../stats.mjs';
import { getHistoryLength, getLatestBoard, isGameTerminal, pickNextMove } from '../gameDriver.mjs';
import { UtttSocketClient, safeLeaveAndDisconnect } from '../socketClient.mjs';

async function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function runSinglePvpRoom(roomIdx, config, collector) {
  const playerX = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: config.timeoutMs,
    label: `pvp-r${roomIdx}-X`,
  });
  const playerO = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: config.timeoutMs,
    label: `pvp-r${roomIdx}-O`,
  });

  let roomId = null;
  let roomClosedCleanly = false;

  try {
    const [connX, connO] = await Promise.all([playerX.connect(), playerO.connect()]);
    collector.record('pvp_connect_ms', connX.connectLatencyMs);
    collector.record('pvp_connect_ms', connO.connectLatencyMs);

    // 1. Create room (Player X)
    const createSentAt = playerX.emit('create_room', {
      type: 'CLIENT',
      message: `perf room ${roomIdx}`,
    });
    const joinedX = await playerX.waitFor('player_joined');
    collector.record('create_room_ms', joinedX.receivedAt - createSentAt);
    roomId = joinedX.data?.room;
    if (!roomId) {
      throw new Error(`create_room response missing room id: ${JSON.stringify(joinedX.data)}`);
    }
    collector.increment('rooms_created', 1);

    // 2. Join room (Player O) — wait for game_started + state_update on both players + player_joined on O
    const joinSentAt = playerO.emit('join_room', {
      type: 'CLIENT',
      room: roomId,
      message: `perf join ${roomIdx}`,
    });
    const [, stateXInit, , stateOInit] = await Promise.all([
      playerX.waitFor('game_started'),
      playerX.waitFor('state_update'),
      playerO.waitFor('game_started'),
      playerO.waitFor('state_update'),
      playerO.waitFor('player_joined'),
    ]);
    const joinCompletedAt = Math.max(stateXInit.receivedAt, stateOInit.receivedAt);
    collector.record('join_room_ms', joinCompletedAt - joinSentAt);
    collector.record('state_update_bytes', stateXInit.bytes);

    // 3. Play alternating legal moves
    let currentState = stateXInit.data?.state;
    const targetMoves = config.profileConfig.pvpMovesPerRoom;
    for (let moveNum = 0; moveNum < targetMoves; moveNum += 1) {
      const latestBoard = getLatestBoard(currentState);
      if (!latestBoard || isGameTerminal(latestBoard)) {
        break;
      }

      const move = pickNextMove(latestBoard, { seed: roomIdx * 31 + moveNum * 7 });
      if (!move) break;

      const expectedHistoryLen = getHistoryLength(currentState) + 1;
      const mover = latestBoard.xIsNext ? playerX : playerO;
      const opponent = latestBoard.xIsNext ? playerO : playerX;

      const moveSentAt = mover.emit('move_made', {
        type: 'CLIENT',
        room: roomId,
        i: move.i,
        j: move.j,
      });

      const [moverStateEvt, oppStateEvt] = await Promise.all([
        mover.waitFor('state_update', {
          predicate: (d) => getHistoryLength(d?.state) === expectedHistoryLen,
        }),
        opponent.waitFor('state_update', {
          predicate: (d) => getHistoryLength(d?.state) === expectedHistoryLen,
        }),
      ]);

      collector.record('move_mover_rtt_ms', moverStateEvt.receivedAt - moveSentAt);
      collector.record('move_opponent_rtt_ms', oppStateEvt.receivedAt - moveSentAt);
      collector.record('state_update_bytes', moverStateEvt.bytes);
      collector.increment('moves_completed', 1);

      currentState = moverStateEvt.data.state;
    }

    // 4. Chat broadcast latency (pure in-memory Socket.IO path, no DB write)
    const chatCount = config.profileConfig.pvpChatMessagesPerRoom;
    for (let c = 0; c < chatCount; c += 1) {
      const sender = c % 2 === 0 ? playerX : playerO;
      const receiver = c % 2 === 0 ? playerO : playerX;
      const token = `perf-chat-r${roomIdx}-m${c}-${Date.now()}`;
      const chatSentAt = sender.emit('send_message', {
        type: 'CLIENT',
        room: roomId,
        message: token,
      });
      const received = await receiver.waitFor('get_message', {
        predicate: (d) => d?.message === token,
      });
      collector.record('chat_broadcast_ms', received.receivedAt - chatSentAt);
      collector.increment('chat_messages_delivered', 1);
    }

    // 5. Reset board latency (DB write + broadcast)
    const resetSentAt = playerX.emit('reset_board', {
      type: 'CLIENT',
      room: roomId,
      message: 'perf reset',
    });
    const [resetX, resetO] = await Promise.all([
      playerX.waitFor('state_update', { predicate: (d) => getHistoryLength(d?.state) === 1 }),
      playerO.waitFor('state_update', { predicate: (d) => getHistoryLength(d?.state) === 1 }),
    ]);
    collector.record('reset_board_ms', Math.max(resetX.receivedAt, resetO.receivedAt) - resetSentAt);

    // 6. Leave room latency (DB soft-close + room_closed to both players)
    const leaveSentAt = playerX.emit('leave_room', {
      type: 'CLIENT',
      room: roomId,
      message: 'perf leave',
    });
    const [closedX, closedO] = await Promise.all([
      playerX.waitFor('room_closed'),
      playerO.waitFor('room_closed'),
    ]);
    collector.record('leave_room_ms', Math.max(closedX.receivedAt, closedO.receivedAt) - leaveSentAt);
    roomClosedCleanly = true;
    collector.increment('rooms_completed', 1);
  } catch (err) {
    collector.recordError(`pvp_room_${roomIdx}`, err);
  } finally {
    if (!roomClosedCleanly && roomId) {
      await safeLeaveAndDisconnect(playerX, roomId);
    } else {
      playerX.disconnect();
    }
    playerO.disconnect();
  }
}

export async function runPvpLifecycleScenario(config) {
  const startedAt = performance.now();
  const collector = new MetricsCollector();
  const { pvpRooms, pvpRampDelayMs } = config.profileConfig;

  const tasks = [];
  for (let idx = 1; idx <= pvpRooms; idx += 1) {
    tasks.push(runSinglePvpRoom(idx, config, collector));
    if (idx < pvpRooms && pvpRampDelayMs > 0) {
      await sleep(pvpRampDelayMs);
    }
  }
  await Promise.all(tasks);

  const durationMs = performance.now() - startedAt;
  const summary = collector.summary();
  const movesCompleted = summary.counters.moves_completed ?? 0;

  return {
    name: 'pvp',
    status: summary.errorCount === 0 ? 'PASS' : 'WARN',
    durationMs,
    ...summary,
    extras: {
      concurrentRooms: pvpRooms,
      roomsCompleted: summary.counters.rooms_completed ?? 0,
      movesCompleted,
      movesPerSec: Number((movesCompleted / (durationMs / 1000)).toFixed(2)),
    },
  };
}
