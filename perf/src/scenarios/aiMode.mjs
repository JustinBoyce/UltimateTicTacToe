import { performance } from 'node:perf_hooks';
import { MetricsCollector } from '../stats.mjs';
import { getHistoryLength, getLatestBoard, isGameTerminal, pickNextMove } from '../gameDriver.mjs';
import { UtttSocketClient, safeLeaveAndDisconnect } from '../socketClient.mjs';

async function probeAiSupport(config) {
  const probe = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: Math.min(config.timeoutMs, 5000),
    label: 'ai-probe',
  });
  let roomId = null;

  try {
    await probe.connect();
    probe.emit('create_ai_room', {
      type: 'CLIENT',
      difficulty: 'EASY',
      preferredRole: 'X',
      message: 'perf ai capability probe',
    });
    const joined = await probe.waitFor('player_joined', { timeoutMs: 4000 });
    roomId = joined.data?.room ?? null;
    return { supported: true, roomId, client: probe };
  } catch (err) {
    probe.disconnect();
    const isTimeout = err instanceof Error && err.message.includes('Timed out');
    return {
      supported: false,
      reason: isTimeout
        ? 'Deployed backend did not respond to create_ai_room (AI mode not yet deployed on target).'
        : err.message,
    };
  }
}

async function runSingleAiRoom(difficulty, roomIdx, config, collector) {
  const client = new UtttSocketClient({
    socketUrl: config.socketUrl,
    origin: config.origin,
    transport: config.transport,
    timeoutMs: config.timeoutMs,
    label: `ai-${difficulty}-r${roomIdx}`,
  });

  let roomId = null;
  let closedCleanly = false;
  const diffKey = difficulty.toLowerCase();

  try {
    await client.connect();

    const createSentAt = client.emit('create_ai_room', {
      type: 'CLIENT',
      difficulty,
      preferredRole: 'X',
      message: `perf ai ${difficulty} ${roomIdx}`,
    });

    const [joinedEvt, , initStateEvt] = await Promise.all([
      client.waitFor('player_joined'),
      client.waitFor('game_started'),
      client.waitFor('state_update'),
    ]);
    collector.record('ai_create_room_ms', initStateEvt.receivedAt - createSentAt);
    roomId = joinedEvt.data?.room;

    let currentState = initStateEvt.data.state;
    const movesPerRoom = config.profileConfig.aiMovesPerRoom;

    for (let turn = 0; turn < movesPerRoom; turn += 1) {
      const board = getLatestBoard(currentState);
      if (!board || isGameTerminal(board)) break;

      const move = pickNextMove(board, { seed: roomIdx * 19 + turn * 5 });
      if (!move) break;

      const expectedAfterHuman = getHistoryLength(currentState) + 1;
      const moveSentAt = client.emit('move_made', {
        type: 'CLIENT',
        room: roomId,
        i: move.i,
        j: move.j,
      });

      const humanStateEvt = await client.waitFor('state_update', {
        predicate: (d) => getHistoryLength(d?.state) === expectedAfterHuman,
      });
      collector.record('ai_human_move_ms', humanStateEvt.receivedAt - moveSentAt);
      currentState = humanStateEvt.data.state;

      const boardAfterHuman = getLatestBoard(currentState);
      if (!boardAfterHuman || isGameTerminal(boardAfterHuman)) break;

      // Measure AI think + minimum 400ms UX delay + DB save + broadcast
      const aiStateEvt = await client.waitFor('state_update', {
        predicate: (d) => getHistoryLength(d?.state) === expectedAfterHuman + 1,
      });
      collector.record(`ai_response_${diffKey}_ms`, aiStateEvt.receivedAt - humanStateEvt.receivedAt);
      collector.record('ai_response_all_ms', aiStateEvt.receivedAt - humanStateEvt.receivedAt);
      collector.increment(`ai_moves_${diffKey}`, 1);
      currentState = aiStateEvt.data.state;
    }

    client.emit('leave_room', { type: 'CLIENT', room: roomId, message: 'perf ai teardown' });
    await client.waitFor('room_closed');
    closedCleanly = true;
  } catch (err) {
    collector.recordError(`ai_${diffKey}_r${roomIdx}`, err);
  } finally {
    if (!closedCleanly && roomId) {
      await safeLeaveAndDisconnect(client, roomId);
    } else {
      client.disconnect();
    }
  }
}

export async function runAiModeScenario(config) {
  const startedAt = performance.now();
  const probe = await probeAiSupport(config);

  if (!probe.supported) {
    return {
      name: 'ai',
      status: 'SKIP',
      note: probe.reason,
      durationMs: performance.now() - startedAt,
      metrics: {},
      counters: {},
      errorCount: 0,
      errors: [],
      extras: { aiSupportedOnTarget: false },
    };
  }

  // Tear down the probe room cleanly before running measurements
  await safeLeaveAndDisconnect(probe.client, probe.roomId);

  const collector = new MetricsCollector();
  const { aiDifficulties, aiRoomsPerDifficulty } = config.profileConfig;

  for (const difficulty of aiDifficulties) {
    await Promise.all(
      Array.from({ length: aiRoomsPerDifficulty }, (_, idx) =>
        runSingleAiRoom(difficulty, idx + 1, config, collector)
      )
    );
  }

  const summary = collector.summary();
  return {
    name: 'ai',
    status: summary.errorCount === 0 ? 'PASS' : 'WARN',
    durationMs: performance.now() - startedAt,
    ...summary,
    extras: {
      aiSupportedOnTarget: true,
      difficulties: aiDifficulties,
      roomsPerDifficulty: aiRoomsPerDifficulty,
    },
  };
}
