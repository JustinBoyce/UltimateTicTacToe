import path from 'node:path';
import { performance } from 'node:perf_hooks';
import { formatHelp, isProductionTarget, parseCliArgs } from './config.mjs';
import { evaluateThresholds } from './stats.mjs';
import { renderConsoleReport, writeReports } from './reporter.mjs';
import { runFrontendScenario } from './scenarios/frontend.mjs';
import { runConnectScenario } from './scenarios/connect.mjs';
import { runPvpLifecycleScenario } from './scenarios/pvpLifecycle.mjs';
import { runReconnectScenario } from './scenarios/reconnect.mjs';
import { runDeepGameScenario } from './scenarios/deepGame.mjs';
import { runAiModeScenario } from './scenarios/aiMode.mjs';

const SCENARIO_RUNNERS = {
  frontend: runFrontendScenario,
  connect: runConnectScenario,
  pvp: runPvpLifecycleScenario,
  reconnect: runReconnectScenario,
  'deep-game': runDeepGameScenario,
  ai: runAiModeScenario,
};

function findScenario(results, name) {
  return results.find((s) => s.name === name);
}

function p95Of(results, scenarioName, metricName) {
  return findScenario(results, scenarioName)?.metrics?.[metricName]?.p95 ?? null;
}

function buildSloChecks(results, thresholds) {
  const totalErrors = results.reduce((acc, s) => acc + (s.errorCount ?? 0), 0);
  const totalOps = results.reduce((acc, s) => {
    const scenarioOps = Object.entries(s.metrics || {}).reduce((sum, [metricName, stat]) => {
      if (metricName.endsWith('_bytes')) return sum;
      return sum + (stat.count ?? 0);
    }, 0);
    return acc + scenarioOps;
  }, 0);
  const errorRate = totalOps + totalErrors > 0 ? totalErrors / (totalOps + totalErrors) : 0;

  const pvpScenario = findScenario(results, 'pvp');
  const pvpRoomsTotal = pvpScenario?.extras?.concurrentRooms ?? 0;
  const pvpRoomsCompleted = pvpScenario?.extras?.roomsCompleted ?? 0;
  const pvpRoomFailureRate =
    pvpRoomsTotal > 0 ? (pvpRoomsTotal - pvpRoomsCompleted) / pvpRoomsTotal : null;

  return evaluateThresholds([
    {
      name: 'Frontend HTML p95',
      actual: p95Of(results, 'frontend', 'frontend_html_total_ms'),
      threshold: thresholds.frontendHtmlP95Ms,
      unit: 'ms',
    },
    {
      name: 'Frontend Asset p95',
      actual: p95Of(results, 'frontend', 'frontend_asset_total_ms'),
      threshold: thresholds.frontendAssetP95Ms,
      unit: 'ms',
    },
    {
      name: 'Socket Connect p95',
      actual: p95Of(results, 'connect', 'socket_connect_ms'),
      threshold: thresholds.socketConnectP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP create_room p95',
      actual: p95Of(results, 'pvp', 'create_room_ms'),
      threshold: thresholds.createRoomP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP join_room p95',
      actual: p95Of(results, 'pvp', 'join_room_ms'),
      threshold: thresholds.joinRoomP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP move_made mover p95',
      actual: p95Of(results, 'pvp', 'move_mover_rtt_ms'),
      threshold: thresholds.moveMadeP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP move_made opponent p95',
      actual: p95Of(results, 'pvp', 'move_opponent_rtt_ms'),
      threshold: thresholds.moveMadeP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP chat broadcast p95',
      actual: p95Of(results, 'pvp', 'chat_broadcast_ms'),
      threshold: thresholds.chatBroadcastP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP reset_board p95',
      actual: p95Of(results, 'pvp', 'reset_board_ms'),
      threshold: thresholds.resetBoardP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP leave_room p95',
      actual: p95Of(results, 'pvp', 'leave_room_ms'),
      threshold: thresholds.leaveRoomP95Ms,
      unit: 'ms',
    },
    {
      name: 'Reconnect recovery p95',
      actual: p95Of(results, 'reconnect', 'reconnect_ms'),
      threshold: thresholds.reconnectP95Ms,
      unit: 'ms',
    },
    {
      name: 'AI EASY response p95',
      actual: p95Of(results, 'ai', 'ai_response_easy_ms'),
      threshold: thresholds.aiEasyMoveP95Ms,
      unit: 'ms',
    },
    {
      name: 'AI MEDIUM response p95',
      actual: p95Of(results, 'ai', 'ai_response_medium_ms'),
      threshold: thresholds.aiMediumMoveP95Ms,
      unit: 'ms',
    },
    {
      name: 'AI HARD response p95',
      actual: p95Of(results, 'ai', 'ai_response_hard_ms'),
      threshold: thresholds.aiHardMoveP95Ms,
      unit: 'ms',
    },
    {
      name: 'PvP room failure rate',
      actual: pvpRoomFailureRate,
      threshold: thresholds.maxErrorRate,
      unit: '%',
    },
    {
      name: 'Overall error rate',
      actual: errorRate,
      threshold: thresholds.maxErrorRate,
      unit: '%',
    },
  ]);
}

async function main() {
  let config;
  try {
    config = parseCliArgs();
  } catch (err) {
    console.error(`Error: ${err.message}\n`);
    console.error(formatHelp());
    process.exit(2);
  }

  if (config.help) {
    console.log(formatHelp());
    process.exit(0);
  }

  if (
    config.profile === 'stress' &&
    isProductionTarget(config.socketUrl) &&
    !config.confirmProdStress
  ) {
    console.error(
      'Refusing to run the "stress" profile against a non-local backend without --confirm-prod-stress.\n' +
        'Use --profile smoke or --profile load, or pass --confirm-prod-stress if you intentionally want to stress production.'
    );
    process.exit(2);
  }

  console.log(
    `Starting UTTT performance suite (profile=${config.profile}, scenarios=${config.scenarios.join(',')})...`
  );
  const suiteStart = performance.now();
  const scenarioResults = [];

  for (const name of config.scenarios) {
    const runner = SCENARIO_RUNNERS[name];
    console.log(`→ Running scenario: ${name}`);
    const result = await runner(config);
    scenarioResults.push(result);
    console.log(
      `  Done: ${name} [${result.status}] in ${(result.durationMs / 1000).toFixed(2)}s (errors=${result.errorCount})`
    );
  }

  const totalDurationMs = performance.now() - suiteStart;
  const slo = buildSloChecks(scenarioResults, config.thresholds);

  const report = {
    meta: {
      timestamp: new Date().toISOString(),
      profile: config.profile,
      webUrl: config.webUrl,
      socketUrl: config.socketUrl,
      origin: config.origin,
      transport: config.transport,
      scenarios: config.scenarios,
      durationMs: Math.round(totalDurationMs),
    },
    scenarios: scenarioResults,
    slo,
  };

  console.log('');
  console.log(renderConsoleReport(report));

  if (!config.noReport) {
    const resolvedDir = path.resolve(process.cwd(), config.reportDir);
    const paths = await writeReports(report, resolvedDir);
    console.log(`\nReports written to:\n  - ${paths.jsonPath}\n  - ${paths.mdPath}`);
  }

  if (config.strictSlo && !slo.passed) {
    process.exit(1);
  }
  process.exit(0);
}

main().catch((err) => {
  console.error('Unhandled error running performance suite:', err);
  process.exit(1);
});
