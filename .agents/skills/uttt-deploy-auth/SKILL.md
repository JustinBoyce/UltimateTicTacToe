---
name: uttt-deploy-auth
description: >-
  Use this skill when setting up local development, authenticating, verifying
  access, or deploying the Ultimate Tic Tac Toe (UTTT) project to Railway
  (Spring Boot Socket.IO backend), Supabase (PostgreSQL database), and GitHub
  Pages (React/Vite frontend).
---

# UTTT Authentication & Deployment Workflow

Runbook for authenticating with, verifying access to, running locally, and
deploying all three parts of the Ultimate Tic Tac Toe stack.

> **Repository check:** Always work in the **`UltimateTicTacToe/`** monorepo
> (`C:\Users\Justin\ReactProjects\UltimateTicTacToe`, remote
> `JustinBoyce/UltimateTicTacToe`, active branch `uttt_v2`):
> - `API/` — Spring Boot 3.5 + JPA + Flyway + `netty-socketio`
> - `Web/` — React 18 + Vite 5 + `gh-pages`
> - `docker-compose.yml` — local Postgres 16
>
> Ignore the older standalone `C:\Users\Justin\ReactProjects\UTTTAPI\` folder
> unless explicitly asked to inspect legacy code.

## 1. Access & Tooling Checklist

Before deploying, verify access for each target:

| Target | Auth Path | Version / Project | Verification Command |
|--------|-----------|-------------------|----------------------|
| **GitHub & GH Pages** | `gh` CLI (signed in as `JustinBoyce`, SSH) | Repo `JustinBoyce/UltimateTicTacToe` | `gh auth status` |
| **Railway (Backend)** | `railway` CLI (signed in as `justin154497@gmail.com`) | `v5.91.2`; project `believable-creativity` (`c90b40ed-7b63-4500-ac0a-c35e2330b4c5`, env `production`) | `railway whoami` & `railway list --json` |
| **Supabase (Database)** | `supabase` CLI (signed in via Scoop) | `v3.7.0` (`C:\Users\Justin\scoop\shims\supabase.exe`); project `hqovvjvdzrzageebeecx` | `supabase projects list` |
| **Local Postgres / Tests** | Docker Desktop | `29.4.3` | `docker info --format "{{.ServerVersion}}"` |

> **Windows sandbox note:** `gh`, `railway`, `supabase`, and `docker` read
> user-profile config/keyring/named pipes (`%APPDATA%\GitHub CLI`,
> `%USERPROFILE%\.railway`, `%USERPROFILE%\.supabase`, Docker named pipe).
> Agent calls to those CLIs must run outside the sandbox.

> **Secret hygiene:** Never commit `.env` files, paste secrets into chat, or
> echo database passwords/tokens into logs. Store secrets in platform
> dashboards (Railway / GitHub) or gitignored local `.env` files.

## 2. GitHub & GitHub Pages (Frontend UI)

- **Repository:** `https://github.com/JustinBoyce/UltimateTicTacToe`
- **Branches:** `main`, `uttt_v2` (active), `cursor_improvements`, `gh-pages`
- **Live URL:** `https://justinboyce.github.io/UltimateTicTacToe/` (source: `gh-pages` branch, `/`)

### Auth & Verify
1. Run `gh auth status` (scopes include `repo`, SSH protocol).
2. If expired or missing, run:
   ```powershell
   gh auth login --git-protocol ssh
   ```
3. Verify GitHub Pages state:
   ```powershell
   gh api repos/JustinBoyce/UltimateTicTacToe/pages --jq '{status, html_url, source}'
   ```

### Deploy UI
From `Web/`:
1. Confirm `.env.production` has the live backend URL:
   ```properties
   VITE_SOCKET_URL=https://ultimatetictactoe-production.up.railway.app
   ```
2. Confirm `vite.config.ts` keeps `base: '/UltimateTicTacToe/'`.
3. Run:
   ```powershell
   npm install
   npm run deploy   # runs predeploy (vite build) then gh-pages -d dist
   ```
4. Re-check `gh api repos/JustinBoyce/UltimateTicTacToe/pages` until
   `status` is `"built"`.

## 3. Supabase (PostgreSQL Database)

- **Project:** `JustinBoyce's Project` (ref: `hqovvjvdzrzageebeecx`,
  region: `us-west-2`, host: `db.hqovvjvdzrzageebeecx.supabase.co`,
  Postgres `17.6.1.127`).
- **Schema Management:** Flyway (`API/src/main/resources/db/migration/V1__create_rooms.sql`)
  runs automatically on Spring Boot startup; Hibernate uses `ddl-auto=validate`.

### Auth & Verify
- Installed via Scoop (`scoop install supabase`, currently `v3.7.0`; official
  bucket `https://github.com/supabase/scoop-bucket.git` is also added).
- If a shell does not have `~\scoop\shims` on `PATH` yet, call
  `C:\Users\Justin\scoop\shims\supabase.exe`.
- Verify access and project health:
  ```powershell
  supabase projects list
  ```
- Confirm `status` is `ACTIVE_HEALTHY` (free-tier projects auto-pause to
  `INACTIVE` and transition through `COMING_UP` when resumed in the dashboard).
- To re-authenticate: `supabase login` (or export `SUPABASE_ACCESS_TOKEN` for CI).
- Linking locally (optional — note `supabase/.temp/` is created, so gitignore
  `supabase/.temp/` if not committing Supabase config):
  ```powershell
  cd API
  supabase link --project-ref hqovvjvdzrzageebeecx
  ```

### Database Deployment & Migrations
1. Migrations live under `API/src/main/resources/db/migration/` (named
   `V<N>__description.sql`). Never edit an already-applied migration; add a new
   versioned file instead.
2. When the backend starts with `SPRING_PROFILES_ACTIVE=prod`, Flyway runs
   pending migrations against `DATABASE_URL`.
3. Verify tables exist and `flyway_schema_history` shows the latest version
   with `success = true`.
4. Include `?sslmode=require` on the JDBC URL. Railway has
   `ipv6EgressEnabled: false` and Supabase's direct host is IPv6-only (`AAAA`),
   so production uses the **IPv4 Session Pooler**:
   `jdbc:postgresql://aws-1-us-west-2.pooler.supabase.com:5432/postgres?sslmode=require`
   with `DATABASE_USERNAME=postgres.hqovvjvdzrzageebeecx`.

## 4. Railway (Spring Boot + Socket.IO Backend)

- **CLI:** Installed globally via `npm install -g @railway/cli` (`v5.91.2`).
- **Project:** `believable-creativity` (`c90b40ed-7b63-4500-ac0a-c35e2330b4c5`),
  environment `production` (`c9f4059d-1edf-4b4f-98e7-08e078148280`),
  service `utttapi` (`80d9a8ab-af45-4d8e-9ff0-69e043b39ae5`).
- **Live URL:** `https://utttapi-production.up.railway.app` (target port `8085`).
  *(Note: `Web/.env.production` must match this URL before redeploying GH Pages.)*
- **Java Version:** `pom.xml` targets Java 21 (local machine has JDK 24.0.1).

### Auth & Verify
```powershell
railway whoami
railway list --json
cd API
railway link -p believable-creativity -e production
railway status
```
To re-authenticate: `railway login` (or export `RAILWAY_TOKEN` / `RAILWAY_API_TOKEN` in CI).

### Required Production Environment Variables
Per `API/src/main/resources/application-prod.properties`:

| Variable | Required | Notes |
|----------|----------|-------|
| `SPRING_PROFILES_ACTIVE` | Yes | Set to `prod` |
| `DATABASE_URL` | Yes | No default in `application-prod.properties`; e.g. `jdbc:postgresql://...:5432/postgres?sslmode=require` |
| `DATABASE_USERNAME` | Optional | Defaults to `postgres` (override for pooler username `postgres.<ref>`) |
| `DATABASE_PASSWORD` | Yes | Supabase DB password |
| `PORT` | Yes (auto-set by Railway) | Used by `socket-server.port=${PORT}` (NOT `SOCKET_SERVER_PORT`) |
| `SOCKET_SERVER_HOST` | Optional | Defaults to `0.0.0.0` |
| `ALLOWED_ORIGINS` | Optional | Defaults to `https://justinboyce.github.io` (NOT `SOCKET_SERVER_ALLOWED_ORIGINS`) |

> **Config drift warning:** `API/.env.example` and `API/README.md` reference
> `SOCKET_SERVER_PORT`, `SOCKET_SERVER_ALLOWED_ORIGINS`, and a default
> `DATABASE_URL`, whereas `application-prod.properties` actually reads `PORT`,
> `ALLOWED_ORIGINS`, and requires `DATABASE_URL` explicitly.

### Deploy Backend
- Railway root directory for the monorepo must point to `API/` (or configure a
  custom build/start command / Dockerfile targeting `API/`).
- `spring.main.web-application-type=none` is set in `prod` so Netty-Socket.IO
  binds `${PORT}` without Tomcat colliding on 8080.
- After deploy, inspect Railway logs (`railway logs`) for:
  1. Successful Flyway migration validation/execution
  2. Netty-Socket.IO server started on `0.0.0.0:<PORT>`
  3. Origin CORS matching `https://justinboyce.github.io`

## 5. Local Development & Testing

From repo root (`UltimateTicTacToe/`):
1. **Start Postgres 16:**
   ```powershell
   docker compose up -d
   ```
2. **Start API (`local` profile):**
   ```powershell
   cd API
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
   ```
   Defaults: `localhost:8085`, DB `jdbc:postgresql://localhost:5432/uttt`
   (`uttt`/`uttt`), allowed origins `http://localhost:5173,http://127.0.0.1:5173`.
3. **Run tests:**
   ```powershell
   # Unit tests only
   .\mvnw.cmd test

   # Unit + Testcontainers Postgres integration tests (requires Docker)
   $env:RUN_DOCKER_TESTS = "true"
   .\mvnw.cmd test
   ```
4. **Start Frontend:**
   ```powershell
   cd ..\Web
   npm run dev
   ```
   Uses `.env.development` (`VITE_SOCKET_URL=http://localhost:8085`).
