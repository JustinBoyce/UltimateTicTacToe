import { performance } from 'node:perf_hooks';
import { MetricsCollector } from '../stats.mjs';
import { getHistoryLength, getLatestBoard, pickNextMove } from '../gameDriver.mjs';
import { UtttSocketClient, safeLeaveAndDisconnect } from '../socketClient.mjs';

async function runSingleReconnectRoom(roomIdx, config, collector) {
  const playerX = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: config.timeoutMs,
    label: `reconn-r${roomIdx}-X`,
  });
  const playerO = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: config.timeoutMs,
    label: `reconn-r${roomIdx}-O1`,
  });
  let playerO2 = null;
  let roomId = null;
  let closedCleanly = false;

  try {
    await Promise.all([playerX.connect(), playerO.connect()]);

    playerX.emit('create_room', { type: 'CLIENT', message: `reconnect perf ${roomIdx}` });
    const joinedX = await playerX.waitFor('player_joined');
    roomId = joinedX.data?.room;

    playerO.emit('join_room', { type: 'CLIENT', room: roomId, message: 'join' });
    const [, stateXInit, , , joinedO] = await Promise.all([
      playerX.waitFor('game_started'),
      playerX.waitFor('state_update'),
      playerO.waitFor('game_started'),
      playerO.waitFor('state_update'),
      playerO.waitFor('player_joined'),
    ]);

    const playerOToken = joinedO.data?.playerToken;
    if (!playerOToken) {
      throw new Error('Missing playerToken in player_joined response for Player O');
    }

    // Play 2 moves so we verify non-trivial state restoration after reconnect
    let currentState = stateXInit.data.state;
    for (let step = 0; step < 2; step += 1) {
      const board = getLatestBoard(currentState);
      const move = pickNextMove(board, { seed: roomIdx * 13 + step });
      const mover = board.xIsNext ? playerX : playerO;
      const other = board.xIsNext ? playerO : playerX;
      const expectedLen = getHistoryLength(currentState) + 1;

      mover.emit('move_made', { type: 'CLIENT', room: roomId, i: move.i, j: move.j });
      const [s1] = await Promise.all([
        mover.waitFor('state_update', { predicate: (d) => getHistoryLength(d?.state) === expectedLen }),
        other.waitFor('state_update', { predicate: (d) => getHistoryLength(d?.state) === expectedLen }),
      ]);
      currentState = s1.data.state;
    }

    const expectedRestoredLen = getHistoryLength(currentState);

    // Abruptly disconnect Player O and measure server disconnect detection latency on X
    const disconnectAt = performance.now();
    playerO.disconnect();
    const discEvt = await playerX.waitFor('player_disconnected');
    collector.record('disconnect_detect_ms', discEvt.receivedAt - disconnectAt);

    // Connect a fresh socket and emit reconnect_to_room
    playerO2 = new UtttSocketClient({
      socketUrl: config.socketUrl,
      origin: config.origin,
      transport: config.transport,
      timeoutMs: config.timeoutMs,
      label: `reconn-r${roomIdx}-O2`,
    });
    const reconnConn = await playerO2.connect();
    collector.record('reconnect_socket_connect_ms', reconnConn.connectLatencyMs);

    const reconnSentAt = playerO2.emit('reconnect_to_room', {
      type: 'CLIENT',
      room: roomId,
      playerToken: playerOToken,
      message: 'perf reconnect',
    });

    const [reconnX, stateAfterX, reconnO, stateAfterO] = await Promise.all([
      playerX.waitFor('player_reconnected'),
      playerX.waitFor('state_update'),
      playerO2.waitFor('player_reconnected'),
      playerO2.waitFor('state_update'),
    ]);

    const reconnCompleteAt = Math.max(
      reconnX.receivedAt,
      stateAfterX.receivedAt,
      reconnO.receivedAt,
      stateAfterO.receivedAt
    );
    collector.record('reconnect_ms', reconnCompleteAt - reconnSentAt);

    const restoredLen = getHistoryLength(stateAfterO.data?.state);
    if (restoredLen !== expectedRestoredLen) {
      throw new Error(
        `History length mismatch after reconnect: expected ${expectedRestoredLen}, got ${restoredLen}`
      );
    }

    // Make one post-reconnect move to verify gameplay resumes cleanly
    const postBoard = getLatestBoard(stateAfterO.data.state);
    const postMove = pickNextMove(postBoard, { seed: roomIdx * 17 + 9 });
    const postMover = postBoard.xIsNext ? playerX : playerO2;
    const postOther = postBoard.xIsNext ? playerO2 : playerX;
    const postMoveSentAt = postMover.emit('move_made', {
      type: 'CLIENT',
      room: roomId,
      i: postMove.i,
      j: postMove.j,
    });
    const [postState] = await Promise.all([
      postMover.waitFor('state_update', {
        predicate: (d) => getHistoryLength(d?.state) === expectedRestoredLen + 1,
      }),
      postOther.waitFor('state_update', {
        predicate: (d) => getHistoryLength(d?.state) === expectedRestoredLen + 1,
      }),
    ]);
    collector.record('post_reconnect_move_ms', postState.receivedAt - postMoveSentAt);

    // Clean teardown
    playerX.emit('leave_room', { type: 'CLIENT', room: roomId, message: 'perf teardown' });
    await Promise.all([playerX.waitFor('room_closed'), playerO2.waitFor('room_closed')]);
    closedCleanly = true;
    collector.increment('reconnects_verified', 1);
  } catch (err) {
    collector.recordError(`reconnect_room_${roomIdx}`, err);
  } finally {
    if (!closedCleanly && roomId) {
      await safeLeaveAndDisconnect(playerX, roomId);
    } else {
      playerX.disconnect();
    }
    playerO.disconnect();
    if (playerO2) playerO2.disconnect();
  }
}

export async function runReconnectScenario(config) {
  const startedAt = performance.now();
  const collector = new MetricsCollector();
  const count = config.profileConfig.reconnectRooms;

  await Promise.all(
    Array.from({ length: count }, (_, idx) => runSingleReconnectRoom(idx + 1, config, collector))
  );

  const summary = collector.summary();
  return {
    name: 'reconnect',
    status: summary.errorCount === 0 ? 'PASS' : 'WARN',
    durationMs: performance.now() - startedAt,
    ...summary,
    extras: {
      reconnectRooms: count,
      reconnectsVerified: summary.counters.reconnects_verified ?? 0,
    },
  };
}
