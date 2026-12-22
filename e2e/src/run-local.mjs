import fs from 'node:fs';
import net from 'node:net';
import path from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import { E2E_ROOT, ENV_PRESETS, REPO_ROOT } from './config.mjs';

const IS_WIN = process.platform === 'win32';
const LOCAL = ENV_PRESETS.local;

function parseLocalFlags(argv) {
  const localOpts = {
    keepServers: false,
    stopDb: false,
    skipStart: false,
    help: false,
  };
  const forwarded = [];

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--keep-servers') {
      localOpts.keepServers = true;
    } else if (arg === '--stop-db') {
      localOpts.stopDb = true;
    } else if (arg === '--skip-start') {
      localOpts.skipStart = true;
    } else if (arg === '-h' || arg === '--help') {
      localOpts.help = true;
      forwarded.push(arg);
    } else {
      forwarded.push(arg);
    }
  }
  return { localOpts, forwarded };
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function isTcpPortOpen(port, host = '127.0.0.1', timeoutMs = 1000) {
  return new Promise((resolve) => {
    const socket = new net.Socket();
    const done = (ok) => {
      socket.destroy();
      resolve(ok);
    };
    socket.setTimeout(timeoutMs);
    socket.once('connect', () => done(true));
    socket.once('error', () => done(false));
    socket.once('timeout', () => done(false));
    socket.connect(port, host);
  });
}

async function isHttpReady(url, expectText = null) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 2000);
  try {
    const res = await fetch(url, { method: 'GET', cache: 'no-store', signal: controller.signal });
    if (!res.ok) return false;
    if (!expectText) return true;
    const text = await res.text();
    return text.includes(expectText);
  } catch {
    return false;
  } finally {
    clearTimeout(timer);
  }
}

function tailFile(filePath, maxLines = 25) {
  try {
    const lines = fs.readFileSync(filePath, 'utf8').trim().split(/\r?\n/);
    return lines.slice(-maxLines).join('\n');
  } catch {
    return '(no log output)';
  }
}

function killProcessTree(child) {
  if (!child || !child.pid) return;
  try {
    if (IS_WIN) {
      spawnSync('taskkill', ['/PID', String(child.pid), '/T', '/F'], { stdio: 'ignore' });
    } else {
      process.kill(-child.pid, 'SIGTERM');
    }
  } catch {
    try {
      child.kill('SIGTERM');
    } catch {
      // Ignore
    }
  }
}

async function ensurePostgres(skipStart) {
  if (await isTcpPortOpen(5432)) {
    return { startedByScript: false };
  }
  if (skipStart) {
    throw new Error('Local Postgres (port 5432) is not running and --skip-start was set.');
  }
  const res = spawnSync('docker', ['compose', 'up', '-d'], {
    cwd: REPO_ROOT,
    encoding: 'utf8',
  });
  if (res.status !== 0) {
    throw new Error(
      `Failed to start Postgres via "docker compose up -d": ${(res.stderr || res.stdout || '').trim()}`
    );
  }
  const deadline = Date.now() + 30000;
  while (Date.now() < deadline) {
    if (await isTcpPortOpen(5432)) {
      return { startedByScript: true };
    }
    await sleep(500);
  }
  throw new Error('Timed out waiting for local Postgres on port 5432.');
}

async function ensureApi(skipStart, logDir) {
  const probeUrl = `${LOCAL.socketUrl}/socket.io/?EIO=4&transport=polling`;
  if (await isHttpReady(probeUrl, '"sid"')) {
    return { child: null, logPath: null };
  }
  if (skipStart) {
    throw new Error(`Local API (${LOCAL.socketUrl}) is not running and --skip-start was set.`);
  }

  fs.mkdirSync(logDir, { recursive: true });
  const logPath = path.join(logDir, 'local-api.log');
  const outFd = fs.openSync(logPath, 'w');
  const apiDir = path.join(REPO_ROOT, 'API');
  const cmd = IS_WIN
    ? `"${path.join(apiDir, 'mvnw.cmd')}" spring-boot:run -Dspring-boot.run.profiles=local`
    : './mvnw spring-boot:run -Dspring-boot.run.profiles=local';

  const child = spawn(cmd, {
    cwd: apiDir,
    shell: true,
    detached: !IS_WIN,
    stdio: ['ignore', outFd, outFd],
    env: {
      ...process.env,
      AUTH_DEV_LOGIN_ENABLED: process.env.AUTH_DEV_LOGIN_ENABLED ?? 'true',
    },
  });
  fs.closeSync(outFd);

  let exitedCode = null;
  child.on('exit', (code) => {
    exitedCode = code ?? 1;
  });

  const deadline = Date.now() + 120000;
  while (Date.now() < deadline) {
    if (exitedCode !== null) {
      throw new Error(
        `Local API exited prematurely (code ${exitedCode}). Tail of ${logPath}:\n${tailFile(logPath)}`
      );
    }
    if (await isHttpReady(probeUrl, '"sid"')) {
      return { child, logPath };
    }
    await sleep(1000);
  }

  killProcessTree(child);
  throw new Error(
    `Timed out waiting for local API at ${probeUrl}. Tail of ${logPath}:\n${tailFile(logPath)}`
  );
}

async function ensureWeb(skipStart, logDir) {
  if (await isHttpReady(LOCAL.webUrl)) {
    return { child: null, logPath: null };
  }
  if (skipStart) {
    throw new Error(`Local Vite frontend (${LOCAL.webUrl}) is not running and --skip-start was set.`);
  }

  fs.mkdirSync(logDir, { recursive: true });
  const logPath = path.join(logDir, 'local-web.log');
  const outFd = fs.openSync(logPath, 'w');
  const webDir = path.join(REPO_ROOT, 'Web');

  const child = spawn('npm run dev -- --port 5173 --strictPort', {
    cwd: webDir,
    shell: true,
    detached: !IS_WIN,
    stdio: ['ignore', outFd, outFd],
  });
  fs.closeSync(outFd);

  let exitedCode = null;
  child.on('exit', (code) => {
    exitedCode = code ?? 1;
  });

  const deadline = Date.now() + 45000;
  while (Date.now() < deadline) {
    if (exitedCode !== null) {
      throw new Error(
        `Local Vite server exited prematurely (code ${exitedCode}). Tail of ${logPath}:\n${tailFile(logPath)}`
      );
    }
    if (await isHttpReady(LOCAL.webUrl)) {
      return { child, logPath };
    }
    await sleep(500);
  }

  killProcessTree(child);
  throw new Error(
    `Timed out waiting for local Vite server at ${LOCAL.webUrl}. Tail of ${logPath}:\n${tailFile(logPath)}`
  );
}

function runE2eSuite(forwardedArgs) {
  return new Promise((resolve) => {
    const child = spawn(
      process.execPath,
      [path.join(E2E_ROOT, 'src', 'run.mjs'), '--env', 'local', ...forwardedArgs],
      {
        cwd: E2E_ROOT,
        stdio: 'inherit',
      }
    );
    child.on('exit', (code) => resolve(code ?? 1));
  });
}

async function main() {
  const { localOpts, forwarded } = parseLocalFlags(process.argv.slice(2));
  if (localOpts.help) {
    console.log(`
Ultimate Tic Tac Toe - Local E2E Stack Orchestrator

Ensures local Postgres (5432), Spring Boot API (8085), and Vite Web (5173) are running,
executes the generic multi-user E2E test suite against local, and tears down any
servers it started.

Usage:
  node src/run-local.mjs [local-options] [e2e-options]

Local Options:
  --keep-servers    Leave started API/Web servers running after tests finish
  --stop-db         Run "docker compose stop" if Postgres was started by this script
  --skip-start      Fail instead of starting missing local services

All other flags are forwarded to src/run.mjs (e.g. --scenarios, --headed, --json).
`.trim());
    process.exit(0);
  }

  const logDir = path.join(E2E_ROOT, 'reports');
  let dbInfo = { startedByScript: false };
  let apiInfo = { child: null };
  let webInfo = { child: null };
  let exitCode = 1;

  try {
    const isJson = forwarded.includes('--json');
    if (!isJson) {
      console.log('Preparing local UTTT stack (Postgres 5432, API 8085, Vite 5173)...');
    }
    dbInfo = await ensurePostgres(localOpts.skipStart);
    [apiInfo, webInfo] = await Promise.all([
      ensureApi(localOpts.skipStart, logDir),
      ensureWeb(localOpts.skipStart, logDir),
    ]);

    if (!isJson) {
      const started = [
        dbInfo.startedByScript ? 'postgres' : null,
        apiInfo.child ? 'api' : null,
        webInfo.child ? 'web' : null,
      ].filter(Boolean);
      console.log(
        started.length > 0
          ? `Started local services: ${started.join(', ')}`
          : 'Reusing already-running local services.'
      );
    }

    exitCode = await runE2eSuite(forwarded);
  } catch (err) {
    console.error(`Local E2E orchestrator error: ${err instanceof Error ? err.message : err}`);
    exitCode = 1;
  } finally {
    if (!localOpts.keepServers) {
      killProcessTree(webInfo.child);
      killProcessTree(apiInfo.child);
    }
    if (localOpts.stopDb && dbInfo.startedByScript) {
      spawnSync('docker', ['compose', 'stop'], { cwd: REPO_ROOT, stdio: 'ignore' });
    }
  }

  process.exit(exitCode);
}

main();
