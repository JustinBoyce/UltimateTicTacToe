# Ultimate Tic Tac Toe — Deployed Performance Tests

End-to-end performance and load test suite targeting the deployed Ultimate Tic Tac Toe stack:

- **Frontend (GitHub Pages):** `https://justinboyce.github.io/UltimateTicTacToe/`
- **Backend (Railway Socket.IO):** `https://utttapi-production.up.railway.app`
- **Database (Supabase PostgreSQL):** Exercised indirectly through room creation, joins, moves, resets, reconnects, and soft-closes.

## Quick Start

```powershell
cd perf
npm install

# Run unit tests for the perf harness (offline)
npm test

# Run the production-safe smoke performance suite against the deployed app
npm run perf:smoke
```

## Profiles

| Profile | Command | What it runs |
|---------|---------|--------------|
| `smoke` (default) | `npm run perf:smoke` | Safe for production. 2 concurrent PvP rooms, 1 reconnect room, 20-move deep game, 2-client connect waves, frontend asset timings, and AI probe. |
| `load` | `npm run perf:load` | Moderate load: 8 concurrent PvP rooms (16 sockets), 3 reconnect rooms, 30-move deep game, 8-client connect waves. |
| `stress` | `npm run perf:stress -- --confirm-prod-stress` | Heavy ramp test (16 concurrent PvP rooms / 32 sockets, 40-move deep game). Requires `--confirm-prod-stress` when targeting a non-local URL. |

## Scenarios

Run a subset with `--scenarios <comma-separated-list>`:

1. **`frontend`** — Measures HTML TTFB/transfer time and discovered JS/CSS bundle download latency & byte sizes from GitHub Pages, and checks that the deployed JS bundle references the expected Socket.IO host.
2. **`connect`** — Measures concurrent Socket.IO handshake latency with `Origin: https://justinboyce.github.io` and records active transport.
3. **`pvp`** — Spawns pairs of virtual players (`X` and `O`) across concurrent rooms and measures:
   - `create_room` → `player_joined` (DB insert)
   - `join_room` → `game_started` + `state_update` on both clients (DB read + update + room broadcast)
   - `move_made` → `state_update` RTT for both mover and opponent (DB JSONB write + broadcast)
   - `send_message` → `get_message` (in-memory Socket.IO broadcast baseline without DB write)
   - `reset_board` → `state_update` (DB reset write)
   - `leave_room` → `room_closed` (DB soft-close + cleanup)
4. **`reconnect`** — Plays 2 moves, disconnects Player O, measures `player_disconnected` detection latency on X, reconnects a fresh socket using `playerToken`, measures `reconnect_to_room` → `player_reconnected` + `state_update`, verifies board history length, and confirms post-reconnect playability.
5. **`deep-game`** — Plays a longer legal game (20–40 moves, avoiding early sub-board wins when possible) and buckets latency into moves 1–5, 6–15, and 16+ alongside wire payload size in bytes to surface `state.history` JSONB serialization/write growth.
6. **`ai`** — Probes whether the deployed backend supports `create_ai_room`. If not yet deployed, marks the scenario `SKIP` cleanly; if deployed, benchmarks `EASY`, `MEDIUM`, and `HARD` AI move response latencies (including the 400 ms minimum UX delay).

## CLI Options & Targeting Local Dev

```powershell
# Run only frontend + connect checks
node src/run.mjs --profile smoke --scenarios frontend,connect

# Force WebSocket-only transport (skip HTTP long-polling handshake)
node src/run.mjs --profile smoke --transport websocket

# Override concurrent rooms / moves
node src/run.mjs --profile smoke --scenarios pvp --rooms 4 --moves 10

# Run against local Spring Boot + Vite dev servers
node src/run.mjs --profile load --socket-url http://localhost:8085 --web-url http://localhost:5173 --origin http://localhost:5173
```

## Reports & Exit Codes

- Every run prints a formatted latency table (`min`, `avg`, `p50`, `p95`, `p99`, `max`) and SLO evaluation to stdout.
- Unless `--no-report` is passed, timestamped JSON and Markdown reports (plus `latest.json` and `latest.md`) are written to `perf/reports/` (gitignored).
- Exits `0` when all evaluated SLO budgets pass, `1` if any SLO threshold fails (pass `--no-strict` to disable failing exit codes).

## Production Hygiene

- Every scenario tears down rooms via `leave_room` in a `finally` block so active rooms are soft-closed instead of dangling for the 60-second reconnect timeout.
- Note that soft-closed rooms still create `INACTIVE` rows in Supabase's `rooms` table, so prefer `smoke` or `load` against the free-tier production database and reserve `stress` for intentional load testing.
