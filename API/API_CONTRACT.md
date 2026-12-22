# Ultimate Tic Tac Toe - Backend API Contract

## Overview

This document describes the Socket.IO-based API contract for integrating with the Ultimate Tic Tac Toe backend. The backend supports multiple concurrent game rooms, each hosting exactly two players.

**Base Connection:**
- **Host / port:** Configurable via Spring properties and environment variables (see [Configuration](#configuration)).
- **Typical local dev:** `http://localhost:8085` when using default port and host.
- **Protocol:** Socket.IO

---

## Connection Flow

1. **Connect** to the Socket.IO server
2. **Create or Join** a room
3. **Play** the game (make moves, reset board)
4. **Handle** disconnections and reconnections

---

## Data Models

### Message
```typescript
interface Message {
  type: "SERVER" | "CLIENT";
  message: string;
  room?: string;
  playerToken?: string;
  senderName?: string;       // Populated by server on get_message
  senderRole?: "X" | "O";    // Populated by server on get_message
  senderAvatarUrl?: string | null;
}
```

### PlayerIdentity & RoomPlayers
```typescript
interface PlayerIdentity {
  displayName: string;       // User displayName, "Guest", or "Computer (Easy|Medium|Hard)"
  avatarUrl: string | null;
  isGuest: boolean;
  isAi: boolean;
}

interface RoomPlayers {
  X: PlayerIdentity | null;
  O: PlayerIdentity | null;
}
```

### RoomMessage
```typescript
interface RoomMessage extends Message {
  playerRole?: "X" | "O";
  roomStatus: "WAITING_FOR_PLAYER" | "IN_PROGRESS" | "WAITING_RECONNECT" | "ENDED";
  playerToken?: string;  // Seat token (UUID); required for reconnect_to_room
  gameMode?: "PVP" | "AI";
  aiDifficulty?: "EASY" | "MEDIUM" | "HARD";
  aiRole?: "X" | "O";
  players?: RoomPlayers; // Authoritative seat identities (never includes email/sub)
}
```

### Auth & Account Models
```typescript
interface AuthUser {
  id: string;                // User UUID
  displayName: string;
  avatarUrl: string | null;
  email: string | null;      // Returned only to the authenticated owner, never broadcast
  createdAt: string | null;  // ISO-8601 timestamp
}

interface AuthStateMessage {
  authenticated: boolean;
  user?: AuthUser | null;
  sessionToken?: string | null; // Issued once on auth_google; store for handshake auth
  reason?: "SIGNED_IN" | "RESTORED" | "PROFILE_UPDATED" | "SIGNED_OUT" | "SESSION_EXPIRED" | null;
  googleConfigured: boolean;
  googleNonce?: string | null;  // Per-socket OIDC nonce issued while signed out for Google Sign-In replay protection
}

interface AuthErrorMessage {
  code: string;
  message: string;
}

interface MatchStatsBucket {
  played: number;
  wins: number;
  losses: number;
  draws: number;
}

interface AccountSummary {
  user: AuthUser;
  stats: {
    overall: MatchStatsBucket;
    pvp: MatchStatsBucket;
    ai: MatchStatsBucket;
  };
  recentMatches: Array<{
    id: number;
    roomCode: string;
    gameMode: "PVP" | "AI";
    aiDifficulty: "EASY" | "MEDIUM" | "HARD" | null;
    myRole: "X" | "O";
    opponentName: string;
    opponentAvatarUrl: string | null;
    outcome: "WIN" | "LOSS" | "DRAW";
    moveCount: number;
    isDebugModified: boolean;
    endedAt: string | null;
  }>;
  hasMore: boolean;
}
```

### MoveMade
```typescript
interface MoveMade {
  type: "CLIENT";
  room: string;
  i: number;  // Square index (0-8) within the board
  j: number;  // Board index (0-8) within the 3x3 grid
}
```

### State (Compact v2 Wire Format)
```typescript
type MoveTuple = [squareIndex: number, boardIndex: number];

interface State {
  v?: 2;                  // Compact move-log wire format (current)
  initial?: BoardState;   // Present only for non-standard initial states (e.g. set_almost_won)
  moves?: MoveTuple[];    // Ordered [i, j] moves from initial state (replayed client-side)
  history?: BoardState[]; // Legacy v1 fallback (only for non-compact legacy rows)
}

interface BoardState {
  squares: (string | null)[][];  // 9x9 grid: 9 boards, each with 9 squares
  bigSquares: (string | null)[];  // 9-element array for the 3x3 meta-board
  availableBoard: number;  // 0-8 for specific board, 4 means any board
  xIsNext: boolean;  // true if X's turn, false if O's turn
}
```

### StateMessage
```typescript
interface StateMessage {
  state: State;
}
```

### RoomStatus Enum
```typescript
enum RoomStatus {
  WAITING_FOR_PLAYER,  // Room created, waiting for second player
  IN_PROGRESS,         // Game is active
  WAITING_RECONNECT,   // One player disconnected, waiting for reconnection
  ENDED                // Game ended (timeout or both players left)
}
```

---

## Client → Server Events

### Handshake Session Resume & `auth_resume` (Optional)
Clients with a stored `sessionToken` pass it in the Socket.IO v4 `auth` handshake payload (`io(url, { auth: { sessionToken } })`) so the socket is already bound server-side before room events run, and emit `auth_resume` (`{ sessionToken?: string }`) on `connect` to receive the authoritative `auth_state` (`RESTORED`, `SESSION_EXPIRED`, or guest `{ authenticated: false }`, including a per-socket `googleNonce` when signed out and Google Sign-In is configured). Guests omit `sessionToken` and connect normally. Attempting to bind a `sessionToken` via `auth_resume` while already in an active room is rejected with `auth_error` (`IN_ACTIVE_ROOM`).

### `auth_google`
Verifies a Google OIDC ID token (RS256 against Google's JWKS, `iss`, `aud`, `azp`, per-socket `nonce`, and single-use replay protection), upserts the user account, creates a revocable hashed session in `user_sessions` (enforcing active session caps per user), and binds the socket. Rate-limited per socket and per IP, executed on a bounded worker queue, and rejected if the socket is currently in an active room.
- **Payload:** `{ idToken: string }`
- **Response:** `auth_state` (`reason: "SIGNED_IN"`, includes `sessionToken` and `user`) or `auth_error` (`{ code, message }`, e.g., `RATE_LIMITED`, `AUTH_BUSY`, `INVALID_NONCE`, `TOKEN_REPLAYED`, `IN_ACTIVE_ROOM`).

### `auth_logout`
Revokes the current backend session and reverts the socket to guest mode. Rejected if currently in an active room.
- **Payload:** `{}`
- **Response:** `auth_state` (`authenticated: false, reason: "SIGNED_OUT"`) or `auth_error`.

### `update_profile`
Updates the signed-in user's custom `displayName` (`2..24` chars, letters/numbers/spaces/`_ . ' -`). Updates all open sockets for that user and broadcasts `room_players_updated` if currently seated in a room.
- **Payload:** `{ displayName: string }`
- **Response:** `auth_state` (`reason: "PROFILE_UPDATED"`) + optional `room_players_updated`, or `auth_error`.

### `get_account_summary`
Returns the signed-in user's profile, Overall/PvP/AI win-loss-draw stats (excluding debug-modified `set_almost_won` rounds by default), and paginated recent match history.
- **Payload:** `{ historyLimit?: number, historyOffset?: number }` (default limit `20`, max `50`)
- **Response:** `account_summary` (`AccountSummary`) or `auth_error`.

---

### `create_room`
Creates a new game room and automatically adds the creator as player 1 (X). The server assigns a **6-character** room code.

**Payload:**
```typescript
{
  type: "CLIENT",
  room?: string,  // Must be omitted; server rejects client-supplied room IDs
  message?: string
}
```

**Response Events:**
- Success: `player_joined` (RoomMessage) - includes `room` (assigned code), `playerRole: "X"`, `playerToken`, and `roomStatus: "WAITING_FOR_PLAYER"`
- Error: `error` (Message)

**Example:**
```javascript
socket.emit('create_room', {
  type: 'CLIENT',
  message: 'Creating room'
});

socket.on('player_joined', (data) => {
  console.log('Room code:', data.room);
  console.log('Role:', data.playerRole);
  console.log('Token:', data.playerToken); // Store for reconnect after refresh/API restart
});
```

---

### `create_ai_room`
Creates a new single-player room against the server-side computer opponent. The room starts immediately in `IN_PROGRESS`.

**Payload:**
```typescript
{
  type: "CLIENT",
  difficulty: "EASY" | "MEDIUM" | "HARD",
  preferredRole?: "X" | "O" | "RANDOM",  // Defaults to random if omitted
  message?: string
}
```

**Response Events:**
- Success: `player_joined` (RoomMessage) + `game_started` (RoomMessage) + `state_update` (StateMessage), all populated with `gameMode: "AI"`, `aiDifficulty`, and `aiRole`. If `aiRole === "X"`, the server schedules the computer's opening move asynchronously and emits a follow-up `state_update`.
- Error: `error` (Message) — invalid difficulty/role or client already in a room.

---

### `join_room`
Joins an existing room. If the room is full, the request will be rejected.

**Payload:**
```typescript
{
  type: "CLIENT",
  room: string,  // Room ID to join
  message?: string
}
```

**Response Events:**
- Success: `player_joined` (RoomMessage) - includes `playerRole` ("X" or "O")
- If room becomes full: `game_started` (RoomMessage) + `state_update` (StateMessage) - sent to both players
- Error: `error` (Message)

**Example:**
```javascript
socket.emit('join_room', {
  type: 'CLIENT',
  room: 'room-123',
  message: 'Joining room'
});
```

---

### `reconnect_to_room`
Reconnects a player to a room after disconnection or API restart. Requires the `playerToken` issued on join. Opponent disconnect must reconnect within 60 seconds.

**Payload:**
```typescript
{
  type: "CLIENT",
  room: string,  // 6-character room code
  playerToken: string,  // UUID from player_joined / game_started
  message?: string
}
```

**Response Events:**
- Success: `player_reconnected` (RoomMessage) + `state_update` (StateMessage) - sent to both players
- Error: `error` (Message)

**Example:**
```javascript
socket.emit('reconnect_to_room', {
  type: 'CLIENT',
  room: 'ABC123',
  playerToken: savedToken,
  message: 'Reconnecting'
});
```

---

### `move_made`
Makes a move in the game. Only valid if:
- Room exists and is IN_PROGRESS
- Player is in the room
- It's the player's turn

**Payload:**
```typescript
{
  type: "CLIENT",
  room: string,
  i: number,  // Square index (0-8) within the board
  j: number  // Board index (0-8) within the 3x3 grid
}
```

**Response Events:**
- Success: `state_update` (StateMessage) - sent to all players in the room
- Error: `error` (Message) - if move is invalid, not player's turn, or room issues

**Example:**
```javascript
socket.emit('move_made', {
  type: 'CLIENT',
  room: 'room-123',
  i: 4,  // Center square of the board
  j: 0   // First board (top-left)
});
```

**Move Validation:**
- `i` must be 0-8 (square within board)
- `j` must be 0-8 (board within 3x3 grid)
- Move must be on the `availableBoard` (or any board if `availableBoard === 4`)
- Square must be empty
- Board must not be won or tied
- Must be the player's turn

---

### `reset_board`
Resets the game board to initial state. Only valid if player is in the room.

**Payload:**
```typescript
{
  type: "CLIENT",
  room: string,
  message?: string
}
```

**Response Events:**
- Success: `state_update` (StateMessage) - sent to all players in the room
- Error: `error` (Message)

**Example:**
```javascript
socket.emit('reset_board', {
  type: 'CLIENT',
  room: 'room-123',
  message: 'Reset requested'
});
```

---

### `leave_room`
Voluntarily leave the current game room. The server **dissolves the entire room** (Simpler v1): both players are removed from the Socket.IO room, the room is deleted, and any remaining player is notified.

**Payload:**
```typescript
{
  type: "CLIENT",
  room: string,
  message?: string
}
```

**Response Events:**
- `room_closed` (RoomClosedMessage) — sent to the leaving client with `reason: "self_left"`, and to the other client (if any) with `reason: "opponent_left"`. Both include `message` (human-readable) and `room`.
- `error` (Message) — e.g. not in a room or stale mapping.

**RoomClosedMessage:**
```typescript
{
  type: MessageType;
  message: string;
  room: string;
  reason: "opponent_left" | "self_left";
}
```

**Example:**
```javascript
socket.emit('leave_room', {
  type: 'CLIENT',
  room: 'room-123',
  message: 'leave',
});
```

---

### `send_message`
Sends a chat message to other players in the room.

**Payload:**
```typescript
{
  type: "CLIENT",
  room: string,
  message: string
}
```

**Response Events:**
- Success: `get_message` (Message) - sent to other players in the room (not sender)

**Example:**
```javascript
socket.emit('send_message', {
  type: 'CLIENT',
  room: 'room-123',
  message: 'Hello!'
});
```

---

## Server → Client Events

---

### `player_joined`
Emitted when a player successfully joins a room.

**Payload:** RoomMessage
```typescript
{
  type: "SERVER",
  message: "Joined room successfully",
  room: string,
  playerRole: "X" | "O",  // Assigned role
  roomStatus: "WAITING_FOR_PLAYER" | "IN_PROGRESS"
}
```

**Note:** If `roomStatus` is `"IN_PROGRESS"`, the room is now full and the game will start.

---

### `game_started`
Emitted to both players when the second player joins and the game begins.

**Payload:** RoomMessage
```typescript
{
  type: "SERVER",
  message: "Game started",
  room: string,
  playerRole: "X" | "O",  // Your role
  roomStatus: "IN_PROGRESS"
}
```

**Always followed by:** `state_update` with the initial game state.

---

### `state_update`
Emitted whenever the game state changes (move made, board reset, reconnection).

**Payload:** StateMessage (compact v2 move-log; null envelope fields omitted)
```typescript
{
  state: {
    v: 2,
    initial?: BoardState,            // Omitted for standard initial board
    moves: [number, number][]        // Ordered [squareIndex, boardIndex] pairs
  }
}
```

**When received:**
- After a move is made
- After board reset
- After reconnection (to sync state)
- When game starts

---

### `player_disconnected`
Emitted to the remaining player when their opponent disconnects.

**Payload:** RoomMessage
```typescript
{
  type: "SERVER",
  message: "Player disconnected. Waiting for reconnection...",
  room: string,
  playerRole: "X" | "O",  // Your role
  roomStatus: "WAITING_RECONNECT"
}
```

**Reconnection Window:** 60 seconds. If opponent doesn't reconnect, `room_timeout` will be emitted.

---

### `player_reconnected`
Emitted to both players when a disconnected player successfully reconnects.

**Payload:** RoomMessage
```typescript
{
  type: "SERVER",
  message: "Player reconnected. Game resumed.",
  room: string,
  playerRole: "X" | "O",  // Your role
  roomStatus: "IN_PROGRESS"
}
```

**Always followed by:** `state_update` with the current game state.

---

### `room_timeout`
Emitted to the remaining player if the disconnected player doesn't reconnect within 60 seconds.

**Payload:** RoomMessage
```typescript
{
  type: "SERVER",
  message: "Opponent did not reconnect in time. Room closed.",
  room: string,
  playerRole: "X" | "O",  // Your role
  roomStatus: "ENDED"
}
```

**After this event:** The room is cleaned up and no longer exists.

---

### `error`
Emitted when an error occurs (invalid request, room full, etc.).

**Payload:** Message
```typescript
{
  type: "SERVER",
  message: string,  // Error description
  room?: string
}
```

**Common Error Messages:**
- `"Room ID is required"`
- `"Room already exists"`
- `"Room does not exist"`
- `"Failed to join room. Room may not exist or be full."`
- `"You are not in this room"`
- `"Game is not in progress"`
- `"Not your turn"`
- `"Invalid move"`
- `"Failed to reconnect. Room may not exist or you are not the disconnected player."`

---

### `get_message`
Emitted when a chat message is received from another player.

**Payload:** Message
```typescript
{
  type: "SERVER",
  message: string,  // Chat message content
  room: string
}
```

---

## Game Flow Examples

### Example 1: Creating and Joining a Room

**Player 1 (Host):**
```javascript
// 1. Connect
const socket = io('http://localhost:8085');

// 2. Create room (automatically added as player X)
socket.emit('create_room', {
  type: 'CLIENT',
  room: 'room-abc123'
});

// 3. Listen for confirmation
socket.on('player_joined', (data) => {
  console.log('Room created! You are:', data.playerRole); // "X"
  console.log('Room status:', data.roomStatus); // "WAITING_FOR_PLAYER"
  // You are now player 1 (X) and waiting for opponent
});

// 4. Wait for second player...
socket.on('game_started', (data) => {
  console.log('Game started! You are:', data.playerRole); // "X"
  // Status: IN_PROGRESS
});

socket.on('state_update', (data) => {
  // Update game board UI
  updateBoard(data.state);
});
```

**Player 2 (Joiner):**
```javascript
// 1. Connect
const socket = io('http://localhost:8085');

// 2. Join room
socket.emit('join_room', {
  type: 'CLIENT',
  room: 'room-abc123'
});

// 3. Listen for confirmation
socket.on('player_joined', (data) => {
  console.log('Joined room! You are:', data.playerRole);
  // Status: IN_PROGRESS (room is now full)
});

socket.on('game_started', (data) => {
  console.log('Game started! You are:', data.playerRole);
});

socket.on('state_update', (data) => {
  // Update game board UI
  updateBoard(data.state);
});
```

---

### Example 2: Making a Move

```javascript
// Make a move (square 4 in board 0)
socket.emit('move_made', {
  type: 'CLIENT',
  room: 'room-abc123',
  i: 4,  // Center square
  j: 0   // First board
});

// Listen for state update
socket.on('state_update', (data) => {
  // Replay data.state.moves from data.state.initial (or empty initial board) to build BoardState[] history
  const history = materializeStateHistory(data.state);
  const currentBoard = history[history.length - 1];
  console.log('Current turn:', currentBoard.xIsNext ? 'X' : 'O');
  console.log('Available board:', currentBoard.availableBoard);
  // Update UI
});

// Handle errors
socket.on('error', (data) => {
  console.error('Error:', data.message);
  // Show error to user
});
```

---

### Example 3: Handling Disconnection and Reconnection

**When opponent disconnects:**
```javascript
socket.on('player_disconnected', (data) => {
  console.log('Opponent disconnected. Waiting for reconnection...');
  // Show "Waiting for opponent..." message
  // Start 60-second countdown
});
```

**When opponent reconnects:**
```javascript
socket.on('player_reconnected', (data) => {
  console.log('Opponent reconnected!');
  // Hide "Waiting..." message
  // Resume game
});

socket.on('state_update', (data) => {
  // Sync game state after reconnection
  updateBoard(data.state);
});
```

**If timeout occurs:**
```javascript
socket.on('room_timeout', (data) => {
  console.log('Opponent did not reconnect. Room closed.');
  // Show "Game ended" message
  // Allow player to create/join new room
});
```

**Reconnecting after disconnection:**
```javascript
// After reconnecting to socket
socket.on('connect', () => {
  // Reconnect to your room
  socket.emit('reconnect_to_room', {
    type: 'CLIENT',
    room: 'room-abc123'  // Your previous room ID
  });
});

socket.on('player_reconnected', (data) => {
  console.log('You reconnected successfully!');
});

socket.on('error', (data) => {
  if (data.message.includes('reconnect')) {
    console.error('Reconnection failed:', data.message);
    // Room may have timed out or doesn't exist
  }
});
```

---

## Important Notes

1. **Room IDs:** Must be unique strings. Frontend should generate unique IDs (UUIDs, timestamps, etc.).

2. **Player Roles:** 
   - First player to create/join becomes **X**
   - Second player becomes **O**
   - Roles are fixed for the duration of the game

3. **Reconnection Window:** 60 seconds from disconnection. After timeout, the room is closed.

4. **Game State:** `state_update` sends the compact v2 move log (`{ v: 2, initial?, moves: [[squareIndex, boardIndex], ...] }`). Clients deterministically replay `moves` from `initial` (or the standard empty board) to reconstruct full `BoardState[]` history and derive the current board from the last entry.

5. **Turn Management:** Check `boardState.xIsNext` to determine whose turn it is. Only allow moves when it's the player's turn.

6. **Available Board:** 
   - `availableBoard === 4` means any board can be played
   - `availableBoard === 0-8` means only that specific board can be played
   - Frontend should highlight/disable boards accordingly

7. **Error Handling:** Always listen for `error` events and handle them appropriately.

8. **Multiple Rooms:** The backend supports multiple rooms running simultaneously. Each room operates independently.

---

## Connection Lifecycle

```
1. Connect → socket.connect()
2. Create/Join Room → create_room or join_room
3. Game Starts → game_started + state_update
4. Play Game → move_made → state_update
5. (Optional) Reset → reset_board → state_update
5b. Leave / post-game lobby → leave_room → room_closed (self_left / opponent_left); room dissolved
6. Disconnect → player_disconnected (to opponent)
7. Reconnect → reconnect_to_room → player_reconnected + state_update
8. Timeout (if no reconnect) → room_timeout → ENDED
```

---

## Testing Checklist

- [ ] Create room successfully
- [ ] Join room successfully
- [ ] Reject joining full room
- [ ] Make valid moves
- [ ] Reject invalid moves (wrong turn, invalid board/square)
- [ ] Reset board
- [ ] Handle opponent disconnection
- [ ] Reconnect within timeout window
- [ ] Handle timeout after 60 seconds
- [ ] Multiple rooms running simultaneously
- [ ] Chat messages between players

---

## Configuration

Runtime settings use [`application.properties`](src/main/resources/application.properties) plus optional profile files:

| File | When used |
|------|-----------|
| `application.properties` | Always (shared defaults) |
| `application-local.properties` | `SPRING_PROFILES_ACTIVE` includes `local` |
| `application-prod.properties` | `SPRING_PROFILES_ACTIVE` includes `prod` |

### Properties and environment variables

| Property | Env var (override) | Purpose |
|----------|-------------------|---------|
| `spring.datasource.url` | `DATABASE_URL` | JDBC URL (local default: `localhost:5432/uttt`; prod default: Supabase with `sslmode=require`) |
| `spring.datasource.username` | `DATABASE_USERNAME` | DB user (local default `uttt`; prod default `postgres`) |
| `spring.datasource.password` | `DATABASE_PASSWORD` | DB password (**required** in prod; no default) |
| `socket-server.host` | `SOCKET_SERVER_HOST` | Socket.IO bind hostname (e.g. `localhost` for local-only, `0.0.0.0` in production) |
| `socket-server.port` | `PORT` / `SOCKET_SERVER_PORT` | Listen port (default `8085`; prod checks `PORT` first) |
| `socket-server.allowed-origins` | `ALLOWED_ORIGINS` / `SOCKET_SERVER_ALLOWED_ORIGINS` | Explicit CORS / Socket.IO `Origin` allowlist (single or comma-separated origins; validated server-side on every browser handshake; `"null"` is always rejected and `*`/blank fails startup in `prod`) |
| `socket-server.max-frame-payload-length` | `SOCKET_SERVER_MAX_FRAME_BYTES` | Maximum Socket.IO WebSocket frame size in bytes (default `65536`) |
| `socket-server.max-http-content-length` | `SOCKET_SERVER_MAX_HTTP_BYTES` | Maximum Socket.IO HTTP polling body size in bytes (default `65536`) |
| `uttt.ai.search-queue-capacity` | — | Bounded queue capacity for async AI search workers (default `64`) |
| `uttt.auth.google.client-ids` | `GOOGLE_CLIENT_IDS` | Comma-separated allowlist of public Google OAuth Client IDs (Web, plus future iOS/Android) |
| `uttt.auth.session-ttl-days` | `AUTH_SESSION_TTL_DAYS` | Sliding TTL in days for backend-managed sessions (default `7`) |
| `uttt.auth.session-max-lifetime-days` | `AUTH_SESSION_MAX_LIFETIME_DAYS` | Absolute maximum session lifetime in days regardless of sliding refreshes (default `30`) |
| `uttt.auth.max-active-sessions-per-user` | `AUTH_MAX_ACTIVE_SESSIONS_PER_USER` | Maximum concurrent active sessions per user; oldest sessions are revoked when exceeded (default `10`) |
| `uttt.auth.executor-queue-capacity` | `AUTH_EXECUTOR_QUEUE_CAPACITY` | Bounded queue capacity for async Google token verification workers (default `64`) |
| `uttt.auth.rate-limit.per-socket-per-minute` | `AUTH_RATE_LIMIT_PER_SOCKET` | Per-socket auth event limit per minute (default `15`) |
| `uttt.auth.rate-limit.per-ip-per-minute` | `AUTH_RATE_LIMIT_PER_IP` | Per-IP auth event limit per minute (default `60`) |
| `uttt.auth.trust-forwarded-for` | `AUTH_TRUST_FORWARDED_FOR` | Trust rightmost `X-Forwarded-For` entry from edge reverse proxy (default `false`; `true` in `prod`) |
| `uttt.auth.dev-login-enabled` | `AUTH_DEV_LOGIN_ENABLED` | Local-only non-prod test login flag (default `false`; startup fails if enabled under `prod`) |
| `uttt.debug.almost-won-enabled` | `DEBUG_ALMOST_WON_ENABLED` | Local-only `set_almost_won` debug shortcut (default `false`, `true` in `local`; startup fails if enabled under `prod`) |
| `uttt.stats.include-debug-matches` | `STATS_INCLUDE_DEBUG_MATCHES` | Whether rounds using `set_almost_won` count in W/L/D stats (default `false`) |

**Local development:** run with profile `local` so Vite origins are allowed, e.g. `SPRING_PROFILES_ACTIVE=local` (or `--spring.profiles.active=local`).

**Production:** set `SPRING_PROFILES_ACTIVE=prod`, `DATABASE_PASSWORD` (Supabase), and `SOCKET_SERVER_ALLOWED_ORIGINS` to your hosted frontend origin (e.g. `https://yourusername.github.io`). Copy [`API/.env.example`](.env.example) to `API/.env` for local prod runs; on a host, set the same variables in the provider dashboard. Avoid `*` in production unless you accept the security tradeoff.

### Frontend (Vite)

The web app reads `VITE_SOCKET_URL` at build time (see `Web/.env.example` and `Web/FRONTEND.md`). Example:

```javascript
const socket = io(import.meta.env.VITE_SOCKET_URL ?? 'http://localhost:8085'); // dev fallback only; production requires env
```

