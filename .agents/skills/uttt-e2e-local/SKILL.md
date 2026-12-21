---
name: uttt-e2e-local
description: >-
  Use this skill when running live, realistic multi-user end-to-end tests
  against the local Ultimate Tic Tac Toe (UTTT) stack (Docker Postgres 16,
  Spring Boot Socket.IO API on localhost:8085, and React/Vite frontend on
  localhost:5173). Uses a shared generic browser harness to minimize token usage.
---

# UTTT Local Live End-to-End Testing

Runs live multi-user browser E2E tests against the local UTTT stack using the
generic harness in `e2e/`. Do **not** manually click through the app turn-by-turn
with a browser subagent unless specifically debugging a visual bug — run the
single generic script instead.

## What Is Tested (Realistic Multi-User Flows)

1. **`multi-user-pvp` (3 browser users)**: Room create/join (with lowercase code
   normalization), 3rd user invalid-room & full-room error handling, alternating
   PvP moves, move-history time-travel, bidirectional chat, `Set Almost Won` win
   resolution + post-game `Play again`, and clean `Leave Room` teardown.
2. **`reconnect` (2 browser users)**: Plays moves, verifies `sessionStorage`
   room token, triggers a real browser `page.reload()`, verifies auto-reconnect
   and board restoration for both users, then resumes moves.
3. **`ai-mode` (2 concurrent browser users)**: Human-as-X vs Easy AI and
   Human-as-O vs Medium AI (AI opening move) running in parallel, verifies chat
   is hidden in AI mode, `Reset Board`, and clean leave.
4. **`concurrent-rooms` (4+ simultaneous browser users)**: Runs multiple PvP
   rooms in parallel (default `2` rooms = `4` users), verifies unique room IDs,
   concurrent gameplay, and zero cross-room chat leakage.

Every user runs in an isolated Chromium `BrowserContext` (using locally
installed Chrome/Edge) and fails on unexpected `console.error` or `pageerror`.

## Steps

### 1. Ensure E2E Dependencies Exist (One-Time)
Check if `e2e/node_modules/playwright-core` exists. If missing, run:
```powershell
npm --prefix e2e install
```

### 2. Run the Generic Local E2E Orchestrator
Run a single command from repo root (`UltimateTicTacToe/`). It automatically
checks/starts Docker Postgres (`5432`), Spring Boot API (`local` profile on
`8085`), and Vite (`5173`), runs all live multi-user browser scenarios, and
tears down only the servers it started:

```powershell
node e2e/src/run-local.mjs
```

> **Windows sandbox note:** Starting Docker Compose (`docker compose up -d`)
> requires `BypassSandbox: true` because Docker Desktop uses a host named pipe.
> If Postgres, API, and Vite are already running locally, pass `--skip-start`
> (or run `node e2e/src/run.mjs --env local`).

### 3. Common Generic Flags (Customize Without Writing New Code)
- **Minimal token JSON output**: `node e2e/src/run-local.mjs --json`
- **Target specific scenarios**: `node e2e/src/run-local.mjs --scenarios multi-user-pvp,reconnect`
- **More simultaneous users**: `node e2e/src/run-local.mjs --concurrent-rooms 3` (6 users)
- **Reuse/keep local servers running**: `node e2e/src/run-local.mjs --keep-servers`
- **Attach to already-running local servers**: `node e2e/src/run.mjs --env local`
- **Watch browser visually**: `node e2e/src/run-local.mjs --headed`

## Interpreting Results & Triage

- **Exit code `0`**: All selected scenarios passed with zero browser errors.
  Summarize the compact output table directly for the user.
- **Exit code `1`**: Inspect only the failed scenario details:
  1. JSON report: `e2e/reports/latest-local.json`
  2. Failure screenshots (auto-saved on failure only): `e2e/reports/*-failures/*.png`
  3. Local service logs (if started by orchestrator):
     - `e2e/reports/local-api.log`
     - `e2e/reports/local-web.log`
