export const DEPLOYED_DEFAULTS = {
  webUrl: 'https://justinboyce.github.io/UltimateTicTacToe/',
  socketUrl: 'https://utttapi-production.up.railway.app',
  origin: 'https://justinboyce.github.io',
};

export const ALL_SCENARIOS = [
  'frontend',
  'connect',
  'pvp',
  'reconnect',
  'deep-game',
  'ai',
];

export const PROFILES = {
  smoke: {
    description: 'Lightweight production-safe verification of all deployed paths',
    frontendSamples: 3,
    connectConcurrency: 2,
    connectIterations: 2,
    pvpRooms: 2,
    pvpMovesPerRoom: 8,
    pvpChatMessagesPerRoom: 4,
    pvpRampDelayMs: 150,
    reconnectRooms: 1,
    deepGameMoves: 20,
    aiRoomsPerDifficulty: 1,
    aiMovesPerRoom: 2,
    aiDifficulties: ['EASY', 'MEDIUM', 'HARD'],
  },
  load: {
    description: 'Moderate concurrent traffic simulating active multi-room gameplay',
    frontendSamples: 5,
    connectConcurrency: 8,
    connectIterations: 2,
    pvpRooms: 8,
    pvpMovesPerRoom: 12,
    pvpChatMessagesPerRoom: 6,
    pvpRampDelayMs: 120,
    reconnectRooms: 3,
    deepGameMoves: 30,
    aiRoomsPerDifficulty: 2,
    aiMovesPerRoom: 3,
    aiDifficulties: ['EASY', 'MEDIUM', 'HARD'],
  },
  stress: {
    description: 'High concurrency ramp test (requires --confirm-prod-stress against prod URLs)',
    frontendSamples: 8,
    connectConcurrency: 20,
    connectIterations: 2,
    pvpRooms: 16,
    pvpMovesPerRoom: 14,
    pvpChatMessagesPerRoom: 8,
    pvpRampDelayMs: 75,
    reconnectRooms: 5,
    deepGameMoves: 40,
    aiRoomsPerDifficulty: 3,
    aiMovesPerRoom: 3,
    aiDifficulties: ['EASY', 'MEDIUM', 'HARD'],
  },
};

/**
 * Default SLO thresholds (milliseconds for latency, fraction 0-1 for errorRate).
 * Tuned for public internet RTT to GitHub Pages CDN + Railway + Supabase Session Pooler.
 */
export const DEFAULT_THRESHOLDS = {
  frontendHtmlP95Ms: 1500,
  frontendAssetP95Ms: 2000,
  socketConnectP95Ms: 2500,
  createRoomP95Ms: 1500,
  joinRoomP95Ms: 1500,
  moveMadeP95Ms: 1200,
  chatBroadcastP95Ms: 600,
  resetBoardP95Ms: 1500,
  leaveRoomP95Ms: 1500,
  reconnectP95Ms: 2000,
  aiEasyMoveP95Ms: 2000,
  aiMediumMoveP95Ms: 2500,
  aiHardMoveP95Ms: 3500,
  maxErrorRate: 0.02,
};

function parsePositiveInt(value, flagName) {
  const parsed = Number.parseInt(value, 10);
  if (!Number.isFinite(parsed) || parsed <= 0) {
    throw new Error(`Invalid value for ${flagName}: "${value}" (expected positive integer)`);
  }
  return parsed;
}

export function parseCliArgs(argv = process.argv.slice(2), env = process.env) {
  const options = {
    profile: env.PERF_PROFILE || 'smoke',
    webUrl: env.TARGET_WEB_URL || DEPLOYED_DEFAULTS.webUrl,
    socketUrl: env.TARGET_SOCKET_URL || DEPLOYED_DEFAULTS.socketUrl,
    origin: env.TARGET_ORIGIN || DEPLOYED_DEFAULTS.origin,
    scenarios: null,
    transport: env.PERF_TRANSPORT || 'default', // 'default' (polling->ws) or 'websocket'
    timeoutMs: Number.parseInt(env.PERF_TIMEOUT_MS || '15000', 10),
    reportDir: env.PERF_REPORT_DIR || 'reports',
    noReport: false,
    confirmProdStress: false,
    strictSlo: true,
    overrides: {},
    help: false,
  };

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    const next = () => {
      if (i + 1 >= argv.length) {
        throw new Error(`Missing value for flag ${arg}`);
      }
      i += 1;
      return argv[i];
    };

    switch (arg) {
      case '-h':
      case '--help':
        options.help = true;
        break;
      case '--profile':
        options.profile = next();
        break;
      case '--web-url':
        options.webUrl = next();
        break;
      case '--socket-url':
        options.socketUrl = next();
        break;
      case '--origin':
        options.origin = next();
        break;
      case '--scenarios':
        options.scenarios = next()
          .split(',')
          .map((s) => s.trim().toLowerCase())
          .filter(Boolean);
        break;
      case '--transport':
        options.transport = next().toLowerCase();
        break;
      case '--timeout-ms':
        options.timeoutMs = parsePositiveInt(next(), '--timeout-ms');
        break;
      case '--rooms':
        options.overrides.pvpRooms = parsePositiveInt(next(), '--rooms');
        break;
      case '--moves':
        options.overrides.pvpMovesPerRoom = parsePositiveInt(next(), '--moves');
        break;
      case '--deep-moves':
        options.overrides.deepGameMoves = parsePositiveInt(next(), '--deep-moves');
        break;
      case '--report-dir':
        options.reportDir = next();
        break;
      case '--no-report':
        options.noReport = true;
        break;
      case '--no-strict':
        options.strictSlo = false;
        break;
      case '--confirm-prod-stress':
        options.confirmProdStress = true;
        break;
      default:
        throw new Error(`Unknown CLI argument: ${arg}`);
    }
  }

  if (!PROFILES[options.profile]) {
    throw new Error(
      `Unknown profile "${options.profile}". Expected one of: ${Object.keys(PROFILES).join(', ')}`
    );
  }

  if (options.transport !== 'default' && options.transport !== 'websocket') {
    throw new Error(
      `Invalid --transport "${options.transport}". Expected "default" or "websocket".`
    );
  }

  const scenarios = options.scenarios ?? ALL_SCENARIOS;
  for (const scenario of scenarios) {
    if (!ALL_SCENARIOS.includes(scenario)) {
      throw new Error(
        `Unknown scenario "${scenario}". Expected one of: ${ALL_SCENARIOS.join(', ')}`
      );
    }
  }

  const profileConfig = {
    ...PROFILES[options.profile],
    ...options.overrides,
  };

  return {
    ...options,
    scenarios,
    profileConfig,
    thresholds: { ...DEFAULT_THRESHOLDS },
  };
}

export function isProductionTarget(socketUrl) {
  try {
    const host = new URL(socketUrl).hostname.toLowerCase();
    return host !== 'localhost' && host !== '127.0.0.1' && host !== '::1';
  } catch {
    return true;
  }
}

export function formatHelp() {
  return `
Ultimate Tic Tac Toe - Deployed Performance Test Runner

Usage:
  node src/run.mjs [options]

Options:
  --profile <name>         Profile: smoke (default), load, stress
  --scenarios <list>       Comma-separated: ${ALL_SCENARIOS.join(',')}
  --socket-url <url>       Target Socket.IO backend (default: ${DEPLOYED_DEFAULTS.socketUrl})
  --web-url <url>          Target frontend URL (default: ${DEPLOYED_DEFAULTS.webUrl})
  --origin <origin>        Origin header sent to Socket.IO (default: ${DEPLOYED_DEFAULTS.origin})
  --transport <mode>       default (polling->ws) or websocket
  --rooms <n>              Override concurrent PvP room count
  --moves <n>              Override moves per PvP room
  --deep-moves <n>         Override moves in deep-game payload growth scenario
  --timeout-ms <ms>        Per-event timeout in ms (default: 15000)
  --report-dir <dir>       Output directory for JSON/Markdown reports (default: reports)
  --no-report              Skip writing report files to disk
  --no-strict              Exit 0 even when an SLO threshold is exceeded
  --confirm-prod-stress    Required when running --profile stress against a non-local URL
  -h, --help               Show this help text
`.trim();
}
