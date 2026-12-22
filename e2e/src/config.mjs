import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
export const E2E_ROOT = path.resolve(__dirname, '..');
export const REPO_ROOT = path.resolve(E2E_ROOT, '..');

export const ENV_PRESETS = {
  local: {
    webUrl: 'http://localhost:5173/UltimateTicTacToe/',
    socketUrl: 'http://localhost:8085',
    origin: 'http://localhost:5173',
    defaultTimeoutMs: 15000,
  },
  prod: {
    webUrl: 'https://justinboyce.github.io/UltimateTicTacToe/',
    socketUrl: 'https://utttapi-production.up.railway.app',
    origin: 'https://justinboyce.github.io',
    defaultTimeoutMs: 25000,
  },
};

export const ALL_SCENARIOS = [
  'multi-user-pvp',
  'reconnect',
  'ai-mode',
  'concurrent-rooms',
  'accounts',
];

function parsePositiveInt(value, flagName) {
  const parsed = Number.parseInt(value, 10);
  if (!Number.isFinite(parsed) || parsed <= 0) {
    throw new Error(`Invalid value for ${flagName}: "${value}" (expected positive integer)`);
  }
  return parsed;
}

export function parseCliArgs(argv = process.argv.slice(2), env = process.env) {
  let envName = (env.E2E_ENV || 'local').toLowerCase();
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--env' && i + 1 < argv.length) {
      envName = argv[i + 1].toLowerCase();
    }
  }

  if (!ENV_PRESETS[envName]) {
    throw new Error(
      `Unknown --env "${envName}". Expected one of: ${Object.keys(ENV_PRESETS).join(', ')}`
    );
  }

  const preset = ENV_PRESETS[envName];
  const options = {
    env: envName,
    webUrl: env.E2E_WEB_URL || preset.webUrl,
    socketUrl: env.E2E_SOCKET_URL || preset.socketUrl,
    origin: env.E2E_ORIGIN || preset.origin,
    scenarios: null,
    concurrentRooms: Number.parseInt(env.E2E_CONCURRENT_ROOMS || '2', 10),
    moves: Number.parseInt(env.E2E_MOVES || '6', 10),
    timeoutMs: Number.parseInt(env.E2E_TIMEOUT_MS || String(preset.defaultTimeoutMs), 10),
    headed: env.E2E_HEADED === 'true',
    browserPath: env.E2E_BROWSER_PATH || null,
    reportDir: env.E2E_REPORT_DIR || path.join(E2E_ROOT, 'reports'),
    noReport: false,
    json: false,
    skipPreflight: false,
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
      case '--env':
        options.env = next().toLowerCase();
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
      case '--concurrent-rooms':
        options.concurrentRooms = parsePositiveInt(next(), '--concurrent-rooms');
        break;
      case '--moves':
        options.moves = parsePositiveInt(next(), '--moves');
        break;
      case '--timeout-ms':
        options.timeoutMs = parsePositiveInt(next(), '--timeout-ms');
        break;
      case '--headed':
        options.headed = true;
        break;
      case '--browser-path':
        options.browserPath = next();
        break;
      case '--report-dir':
        options.reportDir = path.resolve(next());
        break;
      case '--no-report':
        options.noReport = true;
        break;
      case '--json':
        options.json = true;
        break;
      case '--skip-preflight':
        options.skipPreflight = true;
        break;
      default:
        throw new Error(`Unknown CLI argument: ${arg}`);
    }
  }

  const scenarios = options.scenarios ?? [...ALL_SCENARIOS];
  for (const scenario of scenarios) {
    if (!ALL_SCENARIOS.includes(scenario)) {
      throw new Error(
        `Unknown scenario "${scenario}". Expected one of: ${ALL_SCENARIOS.join(', ')}`
      );
    }
  }

  return {
    ...options,
    scenarios,
  };
}

export function formatHelp() {
  return `
Ultimate Tic Tac Toe - Generic Live Multi-User E2E Runner

Usage:
  node src/run.mjs [options]

Options:
  --env <local|prod>       Target environment preset (default: local)
  --web-url <url>          Override target frontend URL
  --socket-url <url>       Override target Socket.IO backend URL
  --origin <origin>        Override expected browser Origin header
  --scenarios <list>       Comma-separated: ${ALL_SCENARIOS.join(',')}
  --concurrent-rooms <n>   Simultaneous PvP rooms in concurrent-rooms (default: 2 -> 4 users)
  --moves <n>              Alternating moves in PvP match test (default: 6)
  --timeout-ms <ms>        Per-assertion timeout in ms (default: 15000 local / 25000 prod)
  --headed                 Run with visible browser windows
  --browser-path <path>    Path to Chrome/Edge/Chromium executable
  --report-dir <dir>       Output directory for JSON/failure artifacts (default: e2e/reports)
  --no-report              Skip writing report files to disk
  --json                   Print compact JSON summary only (minimum tokens)
  --skip-preflight         Skip HTTP + Socket.IO handshake preflight check
  -h, --help               Show this help text
`.trim();
}
