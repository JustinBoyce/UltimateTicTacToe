# UTTT Generic Live Multi-User E2E Suite

Shared Playwright-based live browser end-to-end test suite for Ultimate Tic Tac
Toe, used by both the `uttt-e2e-local` and `uttt-e2e-prod` skills.

Uses your locally installed Chrome or Edge binary via `playwright-core` (no
browser downloads required) and isolates every simulated user in its own
`BrowserContext` (`sessionStorage`, DOM, and Socket.IO connection).

## Setup

```powershell
npm --prefix e2e install
```

## Usage

```powershell
# Local (auto-starts Docker Postgres, Spring Boot API, and Vite if needed, then cleans up)
npm --prefix e2e run e2e:local

# Local (attach to already-running local servers)
npm --prefix e2e run e2e:local:attach

# Production (GitHub Pages + Railway + Supabase)
npm --prefix e2e run e2e:prod

# Run specific scenarios or compact JSON mode
node e2e/src/run.mjs --env prod --scenarios multi-user-pvp,reconnect --json
```

Run `node e2e/src/run.mjs --help` or `node e2e/src/run-local.mjs --help` for all flags.
