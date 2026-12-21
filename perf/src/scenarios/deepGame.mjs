import { performance } from 'node:perf_hooks';
import { MetricsCollector } from '../stats.mjs';
import { getLatestBoard, isGameTerminal, pickNextMove } from '../gameDriver.mjs';
import { UtttSocketClient, safeLeaveAndDisconnect } from '../socketClient.mjs';

/**
 * Measures latency and wire-payload scaling as state.history grows over a long game.
 * Because the backend persists and broadcasts the full state.history array on every move,
 * comparing early vs mid vs late move RTT detects JSONB serialization/DB write degradation.
 */
export async function runDeepGameScenario(config) {
  const startedAt = performance.now();
  const collector = new MetricsCollector();
  const targetMoves = config.profileConfig.deepGameMoves;

  const playerX = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: config.timeoutMs,
    label: 'deep-X',
  });
  const playerO = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: config.timeoutMs,
    label: 'deep-O',
  });

  let roomId = null;
  let closedCleanly = false;
  let firstPayloadBytes = null;
  let lastPayloadBytes = null;
  let movesPlayed = 0;

  try {
    await Promise.all([playerX.connect(), playerO.connect()]);

    playerX.emit('create_room', { type: 'CLIENT', message: 'deep-game perf' });
    const joinedX = await playerX.waitFor('player_joined');
    roomId = joinedX.data?.room;

    playerO.emit('join_room', { type: 'CLIENT', room: roomId, message: 'deep-game join' });
    const [, initStateX] = await Promise.all([
      playerX.waitFor('game_started'),
      playerX.waitFor('state_update'),
      playerO.waitFor('game_started'),
      playerO.waitFor('state_update'),
      playerO.waitFor('player_joined'),
    ]);

    let currentState = initStateX.data.state;
    firstPayloadBytes = initStateX.bytes;
    lastPayloadBytes = initStateX.bytes;

    for (let moveNum = 1; moveNum <= targetMoves; moveNum += 1) {
      const board = getLatestBoard(currentState);
      if (!board || isGameTerminal(board)) {
        break;
      }

      const move = pickNextMove(board, { avoidEarlyWins: true, seed: moveNum * 11 });
      if (!move) break;

      const mover = board.xIsNext ? playerX : playerO;
      const opponent = board.xIsNext ? playerO : playerX;
      const expectedLen = currentState.history.length + 1;

      const sentAt = mover.emit('move_made', {
        type: 'CLIENT',
        room: roomId,
        i: move.i,
        j: move.j,
      });

      const [moverEvt, oppEvt] = await Promise.all([
        mover.waitFor('state_update', {
          predicate: (d) => d?.state?.history?.length === expectedLen,
        }),
        opponent.waitFor('state_update', {
          predicate: (d) => d?.state?.history?.length === expectedLen,
        }),
      ]);

      const rtt = Math.max(moverEvt.receivedAt, oppEvt.receivedAt) - sentAt;
      collector.record('deep_move_all_ms', rtt);
      if (moveNum <= 5) {
        collector.record('deep_move_early_1_5_ms', rtt);
      } else if (moveNum <= 15) {
        collector.record('deep_move_mid_6_15_ms', rtt);
      } else {
        collector.record('deep_move_late_16plus_ms', rtt);
      }

      collector.record('deep_state_payload_bytes', moverEvt.bytes);
      lastPayloadBytes = moverEvt.bytes;
      currentState = moverEvt.data.state;
      movesPlayed = moveNum;
    }

    playerX.emit('leave_room', { type: 'CLIENT', room: roomId, message: 'deep-game teardown' });
    await Promise.all([playerX.waitFor('room_closed'), playerO.waitFor('room_closed')]);
    closedCleanly = true;
  } catch (err) {
    collector.recordError('deep_game', err);
  } finally {
    if (!closedCleanly && roomId) {
      await safeLeaveAndDisconnect(playerX, roomId);
    } else {
      playerX.disconnect();
    }
    playerO.disconnect();
  }

  const summary = collector.summary();
  const growthPerMove =
    movesPlayed > 0 && firstPayloadBytes !== null && lastPayloadBytes !== null
      ? Math.round((lastPayloadBytes - firstPayloadBytes) / movesPlayed)
      : null;

  return {
    name: 'deep-game',
    status: summary.errorCount === 0 ? 'PASS' : 'WARN',
    durationMs: performance.now() - startedAt,
    ...summary,
    extras: {
      targetMoves,
      movesPlayed,
      initialPayloadBytes: firstPayloadBytes,
      finalPayloadBytes: lastPayloadBytes,
      avgPayloadGrowthBytesPerMove: growthPerMove,
    },
  };
}
