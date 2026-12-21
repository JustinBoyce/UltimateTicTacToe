---
name: uttt-e2e-prod
description: >-
  Use this skill when running live, realistic multi-user end-to-end tests
  against the deployed production Ultimate Tic Tac Toe (UTTT) stack (GitHub
  Pages frontend, Railway Spring Boot Socket.IO backend, and Supabase Postgres).
  Uses a shared generic browser harness to minimize token usage.
---

# UTTT Production Live End-to-End Testing

Runs live multi-user browser E2E tests against the deployed production stack
using the generic harness in `e2e/`:
- **Frontend**: `https://justinboyce.github.io/UltimateTicTacToe/`
- **Backend**: `https://utttapi-production.up.railway.app` (backed by Supabase Postgres)

Do **not** manually click through production turn-by-turn with a browser
subagent unless specifically investigating a visual bug — execute the single
generic script instead.

## Production Safety Guarantees

- Every scenario explicitly clicks `Leave Room` in both normal flow and
  `finally` teardown so no active rooms are left dangling in Supabase.
- Runs lightweight concurrency by default (`2`–`4` simultaneous browser users,
  never stress-test load).
- Runs a fast HTTP + Socket.IO Engine.IO preflight before launching browsers so
  outages or cold-start/CORS issues fail fast with minimal output.

## What Is Tested (Realistic Multi-User Flows)

1. **`multi-user-pvp` (3 browser users)**: Live room creation & lowercase join,
   3rd user invalid-room & full-room error checks, alternating PvP moves, move
   history time-travel, bidirectional chat, `Set Almost Won` win resolution +
   post-game `Play again`, and clean `Leave Room` teardown.
2. **`reconnect` (2 browser users)**: Plays moves, verifies `sessionStorage`
   token, performs real browser `page.reload()`, verifies auto-reconnect and
   restored state on both clients, then continues playing.
3. **`ai-mode` (2 concurrent browser users)**: Runs Human-as-X vs Easy AI and
   Human-as-O vs Medium AI concurrently (skips cleanly if AI UI is not yet
   deployed on prod).
4. **`concurrent-rooms` (4 simultaneous browser users)**: Runs 2 simultaneous
   PvP rooms, verifying distinct room IDs, parallel moves, and zero cross-room
   chat leakage.

## Steps

### 1. Ensure E2E Dependencies Exist (One-Time)
Check if `e2e/node_modules/playwright-core` exists. If missing, run:
```powershell
npm --prefix e2e install
```

### 2. Run the Generic Production E2E Suite
Run a single command from repo root (`UltimateTicTacToe/`):

```powershell
node e2e/src/run.mjs --env prod
```

> **Network / Sandbox note:** Reaching GitHub Pages and Railway requires
> outbound network access. Run this command with `BypassSandbox: true`.

### 3. Common Generic Flags (Customize Without Writing New Code)
- **Minimal token JSON output**: `node e2e/src/run.mjs --env prod --json`
- **Fast smoke subset**: `node e2e/src/run.mjs --env prod --scenarios multi-user-pvp,reconnect`
- **Custom concurrency / move depth**: `node e2e/src/run.mjs --env prod --concurrent-rooms 2 --moves 6`
- **Override target URLs (staging/preview)**: `node e2e/src/run.mjs --env prod --web-url <url> --socket-url <url>`
- **Higher timeout for Railway cold start**: `node e2e/src/run.mjs --env prod --timeout-ms 35000`
- **Watch browser visually**: `node e2e/src/run.mjs --env prod --headed`

## Interpreting Results & Triage

- **Exit code `0`**: All executed scenarios passed on production with zero
  unexpected browser/console errors. Summarize the compact output directly.
- **Exit code `1`**:
  1. Check `e2e/reports/latest-prod.json` and any failure screenshots in
     `e2e/reports/*-failures/*.png`.
  2. If preflight failed on GitHub Pages or Railway, verify deployment status
     and logs using the `uttt-deploy-auth` skill (`gh api`, `railway logs`,
     `supabase projects list`).
