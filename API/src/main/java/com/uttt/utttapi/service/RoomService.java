package com.uttt.utttapi.service;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.uttt.utttapi.auth.AuthException;
import com.uttt.utttapi.auth.AuthService;
import com.uttt.utttapi.auth.AuthenticatedSocketUser;
import com.uttt.utttapi.auth.SocketAuthRegistry;
import com.uttt.utttapi.auth.UserEntity;
import com.uttt.utttapi.game.CompactBoard;
import com.uttt.utttapi.game.GameOutcomeResolver;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.game.ai.AiMove;
import com.uttt.utttapi.match.MatchHistoryService;
import com.uttt.utttapi.messages.Message;
import com.uttt.utttapi.messages.MessageType;
import com.uttt.utttapi.messages.serverMessages.RoomClosedMessage;
import com.uttt.utttapi.messages.serverMessages.RoomMessage;
import com.uttt.utttapi.messages.serverMessages.RoomPlayersUpdatedMessage;
import com.uttt.utttapi.messages.serverMessages.StateMessage;
import com.uttt.utttapi.persistence.RoomEntity;
import com.uttt.utttapi.persistence.RoomMapper;
import com.uttt.utttapi.persistence.RoomPersistenceService;
import com.uttt.utttapi.persistence.RoomRepository;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.room.RoomStatus;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class RoomService {

    private static final int LOCK_STRIPES = 256;
    private static final int MAX_ROOM_ID_INSERT_ATTEMPTS = 20;
    private static final String CREATING_ROOM_SENTINEL = "__CREATING__";

    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerToRoom = new ConcurrentHashMap<>();
    private final Object[] roomLockStripes = new Object[LOCK_STRIPES];
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
    private static final long RECONNECTION_TIMEOUT_SECONDS = 60;
    private static final long DEFAULT_DB_SWEEP_INTERVAL_SECONDS = 300;
    private static final long DEFAULT_RETENTION_DAYS = 30;
    private static final long RETENTION_SWEEP_INTERVAL_HOURS = 24;

    private final SocketIOServer server;
    private final RoomPersistenceService roomPersistenceService;
    private final RoomMapper roomMapper;
    private final RoomIdGenerator roomIdGenerator;
    private final AiTurnScheduler aiTurnScheduler;
    private final SocketAuthRegistry socketAuthRegistry;
    private final AuthService authService;
    private final MatchHistoryService matchHistoryService;
    private final long dbSweepIntervalSeconds;
    private final long retentionDays;

    public RoomService(
            SocketIOServer server,
            RoomPersistenceService roomPersistenceService,
            RoomMapper roomMapper,
            RoomIdGenerator roomIdGenerator,
            AiTurnScheduler aiTurnScheduler) {
        this(server, roomPersistenceService, roomMapper, roomIdGenerator, aiTurnScheduler,
                null, null, null,
                DEFAULT_DB_SWEEP_INTERVAL_SECONDS, DEFAULT_RETENTION_DAYS);
    }

    public RoomService(
            SocketIOServer server,
            RoomPersistenceService roomPersistenceService,
            RoomMapper roomMapper,
            RoomIdGenerator roomIdGenerator,
            AiTurnScheduler aiTurnScheduler,
            SocketAuthRegistry socketAuthRegistry,
            AuthService authService,
            MatchHistoryService matchHistoryService) {
        this(server, roomPersistenceService, roomMapper, roomIdGenerator, aiTurnScheduler,
                socketAuthRegistry, authService, matchHistoryService,
                DEFAULT_DB_SWEEP_INTERVAL_SECONDS, DEFAULT_RETENTION_DAYS);
    }

    @Autowired
    public RoomService(
            SocketIOServer server,
            RoomPersistenceService roomPersistenceService,
            RoomMapper roomMapper,
            RoomIdGenerator roomIdGenerator,
            AiTurnScheduler aiTurnScheduler,
            SocketAuthRegistry socketAuthRegistry,
            AuthService authService,
            MatchHistoryService matchHistoryService,
            @Value("${uttt.rooms.db-sweep-interval-seconds:300}") long dbSweepIntervalSeconds,
            @Value("${uttt.rooms.retention-days:30}") long retentionDays) {
        for (int i = 0; i < LOCK_STRIPES; i++) {
            roomLockStripes[i] = new Object();
        }
        this.server = server;
        this.roomPersistenceService = roomPersistenceService;
        this.roomMapper = roomMapper;
        this.roomIdGenerator = roomIdGenerator;
        this.aiTurnScheduler = aiTurnScheduler;
        this.socketAuthRegistry = socketAuthRegistry;
        this.authService = authService;
        this.matchHistoryService = matchHistoryService;
        this.dbSweepIntervalSeconds = dbSweepIntervalSeconds;
        this.retentionDays = retentionDays;
    }

    public Object getRoomLock(String roomId) {
        if (roomId == null) {
            throw new IllegalArgumentException("roomId must not be null");
        }
        String normalized = RoomIdGenerator.normalize(roomId);
        return roomLockStripes[Math.floorMod(normalized.hashCode(), LOCK_STRIPES)];
    }

    @PostConstruct
    public void init() {
        sweepExpiredReconnectsFromDb();
        scheduler.scheduleAtFixedRate(this::checkReconnectionTimeouts, 5, 5, TimeUnit.SECONDS);
        if (dbSweepIntervalSeconds > 0) {
            scheduler.scheduleAtFixedRate(
                    this::sweepExpiredReconnectsFromDbSafe,
                    dbSweepIntervalSeconds,
                    dbSweepIntervalSeconds,
                    TimeUnit.SECONDS);
        }
        if (retentionDays > 0) {
            scheduler.scheduleAtFixedRate(
                    this::purgeExpiredInactiveRoomsSafe,
                    1,
                    RETENTION_SWEEP_INTERVAL_HOURS,
                    TimeUnit.HOURS);
        }
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
    }

    public Room createRoomAndJoinCreator(SocketIOClient client) {
        UUID sessionId = client.getSessionId();
        if (playerToRoom.putIfAbsent(sessionId, CREATING_ROOM_SENTINEL) != null) {
            log.warn("Player {} already in room or creating room ({})", sessionId, playerToRoom.get(sessionId));
            return null;
        }

        String roomId;
        Room room;
        AuthenticatedSocketUser authUser = getAuthenticatedUser(client);
        UUID playerXUserId = authUser != null ? authUser.userId() : null;
        try {
            UUID playerXToken = UUID.randomUUID();
            RoomEntity entity = insertWithUniqueRoomId(candidate -> playerXUserId != null
                    ? roomPersistenceService.insertNewRoom(candidate, playerXToken, playerXUserId)
                    : roomPersistenceService.insertNewRoom(candidate, playerXToken));
            roomId = entity.getRoomId();
            room = roomMapper.toRoom(entity);
            room.setPlayerXToken(playerXToken);
            room.setPlayerXUserId(playerXUserId);
            if (authUser != null) {
                room.setPlayerXDisplayName(authUser.displayName());
                room.setPlayerXAvatarUrl(authUser.avatarUrl());
            }
            room.setPlayer1(client);
        } catch (RuntimeException ex) {
            playerToRoom.remove(sessionId, CREATING_ROOM_SENTINEL);
            throw ex;
        }

        Object lock = getRoomLock(roomId);
        synchronized (lock) {
            if (!playerToRoom.replace(sessionId, CREATING_ROOM_SENTINEL, roomId)) {
                log.info("Client {} disconnected while creating room {}; soft-closing new room", sessionId, roomId);
                softCloseOrphanCreatedRoom(room);
                return null;
            }
            client.joinRoom(roomId);
            cacheRoom(room);
            log.info("Room {} created; player {} joined as X", roomId, sessionId);
            return room;
        }
    }

    public Room createAiRoom(SocketIOClient client, AiDifficulty difficulty, String preferredRole) {
        UUID sessionId = client.getSessionId();
        if (playerToRoom.putIfAbsent(sessionId, CREATING_ROOM_SENTINEL) != null) {
            log.warn("Player {} already in room or creating room ({})", sessionId, playerToRoom.get(sessionId));
            return null;
        }

        String humanRole = resolveHumanRole(preferredRole);
        String aiRole = "X".equals(humanRole) ? "O" : "X";
        String roomId;
        Room room;
        AuthenticatedSocketUser authUser = getAuthenticatedUser(client);
        UUID humanUserId = authUser != null ? authUser.userId() : null;
        try {
            UUID humanToken = UUID.randomUUID();

            RoomEntity entity = insertWithUniqueRoomId(candidate -> humanUserId != null
                    ? roomPersistenceService.insertNewAiRoom(candidate, humanToken, humanUserId, humanRole, difficulty, aiRole)
                    : roomPersistenceService.insertNewAiRoom(candidate, humanToken, humanRole, difficulty, aiRole));
            roomId = entity.getRoomId();
            room = roomMapper.toRoom(entity);
            room.setGameMode(GameMode.AI);
            room.setAiDifficulty(difficulty);
            room.setAiRole(aiRole);
            room.setStatus(RoomStatus.IN_PROGRESS);
            if ("X".equals(humanRole)) {
                room.setPlayerXToken(humanToken);
                room.setPlayerXUserId(humanUserId);
                if (authUser != null) {
                    room.setPlayerXDisplayName(authUser.displayName());
                    room.setPlayerXAvatarUrl(authUser.avatarUrl());
                }
                room.setPlayer1(client);
            } else {
                room.setPlayerOToken(humanToken);
                room.setPlayerOUserId(humanUserId);
                if (authUser != null) {
                    room.setPlayerODisplayName(authUser.displayName());
                    room.setPlayerOAvatarUrl(authUser.avatarUrl());
                }
                room.setPlayer2(client);
            }
        } catch (RuntimeException ex) {
            playerToRoom.remove(sessionId, CREATING_ROOM_SENTINEL);
            throw ex;
        }

        Object lock = getRoomLock(roomId);
        synchronized (lock) {
            if (!playerToRoom.replace(sessionId, CREATING_ROOM_SENTINEL, roomId)) {
                log.info("Client {} disconnected while creating AI room {}; soft-closing new room", sessionId, roomId);
                softCloseOrphanCreatedRoom(room);
                return null;
            }
            client.joinRoom(roomId);
            cacheRoom(room);

            client.sendEvent("player_joined", roomMessage(
                    "AI room created", roomId, humanRole, RoomStatus.IN_PROGRESS, room));
            client.sendEvent("game_started", roomMessage(
                    "Game started vs Computer", roomId, humanRole, RoomStatus.IN_PROGRESS, room));
            client.sendEvent("state_update", StateMessage.fromGame(room.getGame()));

            log.info("AI room {} created by {} (human={}, ai={}, difficulty={})",
                    roomId, sessionId, humanRole, aiRole, difficulty);

            maybeScheduleAiTurn(room);
        }
        return room;
    }

    public void maybeScheduleAiTurn(Room room) {
        if (room == null || !room.isAiGame()) {
            return;
        }
        if (room.getStatus() != RoomStatus.IN_PROGRESS || room.getGameResult() != null) {
            return;
        }
        if (!room.isAiTurn()) {
            return;
        }
        UltimateTicTacToe game = room.getGame();
        int expectedHistorySize = game.getHistorySize();
        CompactBoard snapshot = game.snapshotCompactBoard();
        String roomId = room.getRoomId();
        AiDifficulty difficulty = room.getAiDifficulty();

        aiTurnScheduler.scheduleAiMove(
                roomId,
                snapshot,
                difficulty,
                move -> applyAiMove(roomId, expectedHistorySize, move));
    }

    private void applyAiMove(String roomId, int expectedHistorySize, AiMove move) {
        Object lock = getRoomLock(roomId);
        synchronized (lock) {
            Room room = rooms.get(roomId);
            if (room == null || !room.isAiGame()) {
                return;
            }
            if (room.getStatus() != RoomStatus.IN_PROGRESS || room.getGameResult() != null) {
                return;
            }
            UltimateTicTacToe game = room.getGame();
            if (game == null || game.getHistorySize() != expectedHistorySize) {
                return;
            }
            if (!room.isAiTurn()) {
                return;
            }

            if (!game.applyMove(move.squareIndex(), move.boardIndex())) {
                log.error("AI produced invalid move {} for room {}", move, roomId);
                return;
            }

            try {
                saveRoom(room);
            } catch (Exception ex) {
                game.undoLastMove();
                room.setGameResult(null);
                room.setStatus(RoomStatus.IN_PROGRESS);
                log.error("Failed to persist AI move {} for room {}; rolled back in-memory state",
                        move, roomId, ex);
                return;
            }

            StateMessage stateMessage = StateMessage.fromGame(game);
            for (SocketIOClient client : server.getRoomOperations(roomId).getClients()) {
                client.sendEvent("state_update", stateMessage);
            }
            log.info("AI ({}) played square={}, board={}, moveCount={}, nextBoard={}, xIsNext={} in room {}",
                    room.getAiDifficulty(), move.squareIndex(), move.boardIndex(),
                    game.getMoveCount(), game.getAvailableBoard(), game.isXNext(), roomId);
        }
    }

    private static String resolveHumanRole(String preferredRole) {
        String trimmed = preferredRole != null ? preferredRole.trim() : null;
        if ("X".equalsIgnoreCase(trimmed)) {
            return "X";
        }
        if ("O".equalsIgnoreCase(trimmed)) {
            return "O";
        }
        return ThreadLocalRandom.current().nextBoolean() ? "X" : "O";
    }

    public Room joinRoom(String roomId, SocketIOClient client) {
        String normalizedRoomId = RoomIdGenerator.normalize(roomId);
        if (!RoomIdGenerator.isValidRoomId(normalizedRoomId)) {
            log.warn("Invalid room id format: {}", roomId);
            return null;
        }

        Object lock = getRoomLock(normalizedRoomId);
        synchronized (lock) {
            Room room = getOrLoadActiveRoom(normalizedRoomId);
            if (room == null) {
                log.warn("Active room {} does not exist", normalizedRoomId);
                return null;
            }

            if (room.getStatus() == RoomStatus.WAITING_RECONNECT) {
                return handleReconnect(client, normalizedRoomId, null);
            }

            if (room.containsPlayer(client)) {
                return room;
            }

            if (room.isFull()) {
                log.warn("Room {} is already full", normalizedRoomId);
                return null;
            }

            if (room.getPlayer2() != null || room.getStatus() != RoomStatus.WAITING_FOR_PLAYER) {
                log.warn("Room {} is not open for joining (status={})", normalizedRoomId, room.getStatus());
                return null;
            }

            AuthenticatedSocketUser authUser = getAuthenticatedUser(client);
            UUID joinerUserId = authUser != null ? authUser.userId() : null;
            if (joinerUserId != null && joinerUserId.equals(room.getPlayerXUserId())) {
                log.warn("User {} attempted to join their own room {}", joinerUserId, normalizedRoomId);
                throw new AuthException("SELF_JOIN_NOT_ALLOWED",
                        "You cannot join your own room with the same account");
            }

            UUID sessionId = client.getSessionId();
            String existingRoomId = playerToRoom.putIfAbsent(sessionId, normalizedRoomId);
            if (existingRoomId != null && !existingRoomId.equals(normalizedRoomId)) {
                log.warn("Player {} is already in room {}", sessionId, existingRoomId);
                return null;
            }

            UUID playerOToken = UUID.randomUUID();
            room.setPlayer2(client);
            room.setPlayerOToken(playerOToken);
            room.setPlayerOUserId(joinerUserId);
            if (authUser != null) {
                room.setPlayerODisplayName(authUser.displayName());
                room.setPlayerOAvatarUrl(authUser.avatarUrl());
            }
            room.setStatus(RoomStatus.IN_PROGRESS);
            room.updateActivity();
            try {
                persistRoom(room);
            } catch (RuntimeException ex) {
                room.setPlayer2(null);
                room.setPlayerOToken(null);
                room.setPlayerOUserId(null);
                room.setPlayerODisplayName(null);
                room.setPlayerOAvatarUrl(null);
                room.setStatus(RoomStatus.WAITING_FOR_PLAYER);
                if (existingRoomId == null) {
                    playerToRoom.remove(sessionId, normalizedRoomId);
                }
                log.error("Failed to persist player {} joining room {}; rolled back in-memory state",
                        sessionId, normalizedRoomId, ex);
                throw ex;
            }

            client.joinRoom(normalizedRoomId);

            StateMessage initialStateMessage = StateMessage.fromGame(room.getGame());
            for (SocketIOClient roomClient : server.getRoomOperations(normalizedRoomId).getClients()) {
                String role = room.getPlayerRole(roomClient);
                roomClient.sendEvent("game_started", roomMessage(
                        "Game started", normalizedRoomId, role, RoomStatus.IN_PROGRESS, room));
                roomClient.sendEvent("state_update", initialStateMessage);
            }
            log.info("Player {} joined room {} as O", sessionId, normalizedRoomId);
            return room;
        }
    }

    public Room getRoom(String roomId) {
        String normalizedRoomId = RoomIdGenerator.normalize(roomId);
        if (normalizedRoomId == null || normalizedRoomId.isEmpty()) {
            return null;
        }
        Room cached = rooms.get(normalizedRoomId);
        if (cached != null) {
            return cached;
        }
        return getOrLoadActiveRoom(normalizedRoomId);
    }

    public UltimateTicTacToe getGame(String roomId) {
        Room room = getRoom(roomId);
        return room != null ? room.getGame() : null;
    }

    public void saveRoom(Room room) {
        if (room == null || room.getDbId() == null) {
            return;
        }
        Optional<GameResult> resolvedOutcome = GameOutcomeResolver.resolveOutcome(room.getGame());
        resolvedOutcome.ifPresent(outcome -> {
            room.setGameResult(outcome);
            room.setStatus(RoomStatus.ENDED);
        });
        room.updateActivity();
        Room updated = roomPersistenceService.saveRoom(room);
        room.setGameResult(updated.getGameResult());
        room.setStatus(updated.getStatus());
        room.setVersion(updated.getVersion());
        cacheRoom(room);

        if (resolvedOutcome.isPresent() && !room.isMatchRecordedForRound() && matchHistoryService != null) {
            try {
                matchHistoryService.recordCompletedRound(room, resolvedOutcome.get());
                room.setMatchRecordedForRound(true);
            } catch (Exception ex) {
                log.error("Failed to record match history for room {} round {}",
                        room.getRoomId(), room.getRoundNumber(), ex);
            }
        }
    }

    public void resetGameState(Room room) {
        aiTurnScheduler.cancelPending(room.getRoomId());
        room.setGame(new UltimateTicTacToe());
        room.setGameResult(null);
        room.setStatus(RoomStatus.IN_PROGRESS);
        room.setRoundNumber(Math.max(1, room.getRoundNumber()) + 1);
        room.setDebugModified(false);
        room.setMatchRecordedForRound(false);
        room.updateActivity();
        persistRoom(room);
    }

    public void cancelPendingAiMove(String roomId) {
        aiTurnScheduler.cancelPending(roomId);
    }

    public void handleDisconnect(SocketIOClient client) {
        UUID sessionId = client.getSessionId();
        String roomId = playerToRoom.get(sessionId);
        if (CREATING_ROOM_SENTINEL.equals(roomId)) {
            if (playerToRoom.remove(sessionId, CREATING_ROOM_SENTINEL)) {
                log.info("Client {} disconnected while creating a room", sessionId);
                return;
            }
            roomId = playerToRoom.get(sessionId);
        }
        if (roomId == null) {
            roomId = findRoomIdByPlayerSession(sessionId);
        }
        if (roomId == null) {
            log.info("Client {} disconnected but was not in any room", sessionId);
            return;
        }

        Object lock = getRoomLock(roomId);
        synchronized (lock) {
            Room room = getOrLoadActiveRoom(roomId);
            if (room == null) {
                playerToRoom.remove(sessionId);
                return;
            }

            if (room.getStatus() == RoomStatus.WAITING_RECONNECT) {
                SocketIOClient connected = getConnectedPlayerByDisconnectedToken(room);
                if (connected != null && connected.getSessionId().equals(sessionId)) {
                    softCloseRoom(room, GameResult.CANCELLED);
                    notifyRoomClosed(room, client, "opponent_left");
                    log.info("Connected player left during reconnect wait; room {} closed", roomId);
                    return;
                }
                playerToRoom.remove(sessionId);
                log.info("Ignoring duplicate disconnect in room {}", roomId);
                return;
            }

            if (room.getStatus() != RoomStatus.IN_PROGRESS) {
                softCloseRoom(room, GameResult.CANCELLED);
                return;
            }

            UUID disconnectedToken = null;
            if (room.getPlayer1() != null && room.getPlayer1().getSessionId().equals(sessionId)) {
                disconnectedToken = room.getPlayerXToken();
            } else if (room.getPlayer2() != null && room.getPlayer2().getSessionId().equals(sessionId)) {
                disconnectedToken = room.getPlayerOToken();
            } else {
                playerToRoom.remove(sessionId);
                return;
            }

            playerToRoom.remove(sessionId);
            aiTurnScheduler.cancelPending(roomId);
            room.setDisconnectedPlayerToken(disconnectedToken);
            room.setStatus(RoomStatus.WAITING_RECONNECT);
            room.setDisconnectTime(Instant.now());
            persistRoom(room);

            if (!room.isAiGame()) {
                SocketIOClient otherPlayer = getConnectedPlayer(room, sessionId);
                if (otherPlayer != null) {
                    otherPlayer.sendEvent("player_disconnected", roomMessage(
                            "Player disconnected. Waiting for reconnection...",
                            roomId,
                            room.getPlayerRole(otherPlayer),
                            RoomStatus.WAITING_RECONNECT,
                            room));
                }
            }
            log.info("Player {} disconnected from room {}", sessionId, roomId);
        }
    }

    public Room handleReconnect(SocketIOClient client, String roomId, String playerToken) {
        String normalizedRoomId = RoomIdGenerator.normalize(roomId);
        if (!RoomIdGenerator.isValidRoomId(normalizedRoomId)) {
            return null;
        }

        if (playerToken == null || playerToken.isBlank()) {
            log.warn("Reconnect to room {} without playerToken", normalizedRoomId);
            return null;
        }

        UUID token;
        try {
            token = UUID.fromString(playerToken);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid playerToken for room {}", normalizedRoomId);
            return null;
        }

        UUID sessionId = client.getSessionId();
        String existingRoomId = playerToRoom.get(sessionId);
        if (existingRoomId != null && !existingRoomId.equals(normalizedRoomId)) {
            log.warn("Client {} is already bound to room {}; rejecting reconnect to room {}",
                    sessionId, existingRoomId, normalizedRoomId);
            return null;
        }

        Object lock = getRoomLock(normalizedRoomId);
        synchronized (lock) {
            Room room = getOrLoadActiveRoom(normalizedRoomId);
            if (room == null) {
                return null;
            }

            String role = room.getRoleForToken(token);
            if (role == null) {
                log.warn("Token does not match any seat in room {}", normalizedRoomId);
                return null;
            }

            UUID seatUserId = room.getUserIdForRole(role);
            AuthenticatedSocketUser reconnectingUser = getAuthenticatedUser(client);
            if (seatUserId != null && (reconnectingUser == null || !seatUserId.equals(reconnectingUser.userId()))) {
                log.warn("Rejecting reconnect to account-bound seat {} (owner {}) in room {} by user {}",
                        role, seatUserId, normalizedRoomId,
                        reconnectingUser != null ? reconnectingUser.userId() : "guest");
                return null;
            }
            if (seatUserId != null && reconnectingUser != null) {
                if ("X".equals(role)) {
                    room.setPlayerXDisplayName(reconnectingUser.displayName());
                    room.setPlayerXAvatarUrl(reconnectingUser.avatarUrl());
                } else {
                    room.setPlayerODisplayName(reconnectingUser.displayName());
                    room.setPlayerOAvatarUrl(reconnectingUser.avatarUrl());
                }
            }

            if (room.getStatus() == RoomStatus.WAITING_RECONNECT) {
                if (!token.equals(room.getDisconnectedPlayerToken())) {
                    log.warn("Token is not the disconnected player for room {}", normalizedRoomId);
                    return null;
                }
                return bindPlayerAndFinalizeReconnect(client, room, normalizedRoomId, role);
            }

            if (room.getStatus() == RoomStatus.IN_PROGRESS || room.getStatus() == RoomStatus.ENDED) {
                return tryReconnectToOpenSlot(client, room, normalizedRoomId, role);
            }

            log.warn("Room {} not accepting reconnect (status: {})", normalizedRoomId, room.getStatus());
            return null;
        }
    }

    public boolean isSessionInRoom(String roomId, UUID sessionId) {
        return roomId != null && roomId.equals(playerToRoom.get(sessionId));
    }

    public boolean isClientInAnyRoom(UUID sessionId) {
        return sessionId != null && playerToRoom.containsKey(sessionId);
    }

    public void onUserDisplayNameUpdated(UUID userId, String newDisplayName) {
        if (userId == null || newDisplayName == null) {
            return;
        }
        for (Room cached : rooms.values().toArray(new Room[0])) {
            String roomId = cached.getRoomId();
            if (roomId == null) {
                continue;
            }
            if (!userId.equals(cached.getPlayerXUserId()) && !userId.equals(cached.getPlayerOUserId())) {
                continue;
            }
            synchronized (getRoomLock(roomId)) {
                Room current = rooms.get(roomId);
                if (current == null) {
                    continue;
                }
                boolean updated = false;
                if (userId.equals(current.getPlayerXUserId())) {
                    current.setPlayerXDisplayName(newDisplayName);
                    updated = true;
                }
                if (userId.equals(current.getPlayerOUserId())) {
                    current.setPlayerODisplayName(newDisplayName);
                    updated = true;
                }
                if (updated) {
                    RoomPlayersUpdatedMessage msg = new RoomPlayersUpdatedMessage(
                            MessageType.SERVER, roomId, current.buildRoomPlayers());
                    for (SocketIOClient roomClient : server.getRoomOperations(roomId).getClients()) {
                        roomClient.sendEvent("room_players_updated", msg);
                    }
                }
            }
        }
    }

    public void leaveRoom(SocketIOClient client) {
        UUID sessionId = client.getSessionId();
        String roomId = playerToRoom.get(sessionId);
        if (roomId == null || CREATING_ROOM_SENTINEL.equals(roomId)) {
            client.sendEvent("error", new Message(MessageType.SERVER, "Not in a room"));
            return;
        }

        Object lock = getRoomLock(roomId);
        synchronized (lock) {
            Room room = getOrLoadActiveRoom(roomId);
            if (room == null || !room.containsPlayer(client)) {
                playerToRoom.remove(sessionId);
                client.sendEvent("error", new Message(MessageType.SERVER, "Room not found"));
                return;
            }

            GameResult result = room.getGameResult() != null ? room.getGameResult() : GameResult.CANCELLED;
            SocketIOClient other = room.getOtherPlayer(client);
            if (other != null) {
                other.sendEvent("room_closed", new RoomClosedMessage(
                        MessageType.SERVER, "Opponent left. Room closed.", roomId, "opponent_left"));
            }
            client.sendEvent("room_closed", new RoomClosedMessage(
                    MessageType.SERVER, "You left the room.", roomId, "self_left"));
            softCloseRoom(room, result);
            log.info("Client {} left room {}", sessionId, roomId);
        }
    }

    public void cleanupRoom(String roomId) {
        aiTurnScheduler.cancelPending(roomId);
        Room room = rooms.remove(roomId);
        if (room != null) {
            detachSockets(room, roomId);
        }
    }

    private void softCloseRoom(Room room, GameResult gameResult) {
        String roomId = room.getRoomId();
        aiTurnScheduler.cancelPending(roomId);
        roomPersistenceService.softClose(room, gameResult);
        cleanupRoom(roomId);
        log.info("Room {} soft-closed with result {}", roomId, gameResult);
    }

    private void checkReconnectionTimeouts() {
        Instant now = Instant.now();
        for (Room room : rooms.values().toArray(new Room[0])) {
            String roomId = room.getRoomId();
            if (roomId == null) {
                continue;
            }
            synchronized (getRoomLock(roomId)) {
                Room current = rooms.get(roomId);
                if (current != null
                        && current.getStatus() == RoomStatus.WAITING_RECONNECT
                        && current.getDisconnectTime() != null) {
                    long elapsed = now.getEpochSecond() - current.getDisconnectTime().getEpochSecond();
                    if (elapsed >= RECONNECTION_TIMEOUT_SECONDS) {
                        SocketIOClient remaining = getConnectedPlayerByDisconnectedToken(current);
                        if (remaining != null) {
                            remaining.sendEvent("room_timeout", roomMessage(
                                    "Opponent did not reconnect in time. Room closed.",
                                    current.getRoomId(),
                                    current.getPlayerRole(remaining),
                                    RoomStatus.ENDED,
                                    current));
                        }
                        softCloseRoom(current, GameResult.RECONNECT_TIMEOUT);
                    }
                }
            }
        }
    }

    private void sweepExpiredReconnectsFromDbSafe() {
        try {
            sweepExpiredReconnectsFromDb();
        } catch (Exception ex) {
            log.error("Periodic DB reconnect sweep failed", ex);
        }
    }

    private void purgeExpiredInactiveRoomsSafe() {
        try {
            purgeExpiredInactiveRooms();
        } catch (Exception ex) {
            log.error("Periodic inactive room retention purge failed", ex);
        }
    }

    void purgeExpiredInactiveRooms() {
        if (retentionDays > 0) {
            Instant cutoff = Instant.now().minus(Duration.ofDays(retentionDays));
            int deleted = roomPersistenceService.purgeInactiveRoomsClosedBefore(cutoff);
            if (deleted > 0) {
                log.info("Purged {} inactive rooms closed before {}", deleted, cutoff);
            }
        }
        if (authService != null) {
            int purgedSessions = authService.purgeExpiredAndRevokedSessions();
            if (purgedSessions > 0) {
                log.info("Purged {} expired/revoked auth sessions", purgedSessions);
            }
        }
    }

    private RoomEntity insertWithUniqueRoomId(Function<String, RoomEntity> inserter) {
        for (int attempt = 0; attempt < MAX_ROOM_ID_INSERT_ATTEMPTS; attempt++) {
            String candidate = roomIdGenerator.generateCandidate();
            try {
                return inserter.apply(candidate);
            } catch (DataIntegrityViolationException ex) {
                if (!isActiveRoomIdUniqueViolation(ex)) {
                    throw ex;
                }
                log.info("Room code collision on {}, retrying (attempt {}/{})",
                        candidate, attempt + 1, MAX_ROOM_ID_INSERT_ATTEMPTS);
            }
        }
        throw new IllegalStateException(
                "Failed to insert unique active room id after " + MAX_ROOM_ID_INSERT_ATTEMPTS + " attempts");
    }

    private static boolean isActiveRoomIdUniqueViolation(Throwable ex) {
        Throwable curr = ex;
        while (curr != null) {
            if (curr instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                return true;
            }
            String msg = curr.getMessage();
            if (msg != null && msg.contains("uq_rooms_active_room_id")) {
                return true;
            }
            curr = curr.getCause();
        }
        return false;
    }

    private void softCloseOrphanCreatedRoom(Room room) {
        try {
            roomPersistenceService.softClose(room, GameResult.CANCELLED);
        } catch (Exception ex) {
            log.error("Failed to soft-close orphan room {} created before client disconnect", room.getRoomId(), ex);
        }
    }

    void sweepExpiredReconnectsFromDb() {
        Instant cutoff = Instant.now().minusSeconds(RECONNECTION_TIMEOUT_SECONDS);
        var expiredRefs = roomPersistenceService.findExpiredReconnectRefs(cutoff);
        for (RoomRepository.ExpiredRoomRef ref : expiredRefs) {
            String roomId = ref.getRoomId();
            Long dbId = ref.getId();
            if (roomId == null || dbId == null) {
                continue;
            }
            synchronized (getRoomLock(roomId)) {
                boolean closed;
                try {
                    closed = roomPersistenceService.softCloseIfStillExpiredReconnect(dbId, cutoff);
                } catch (ObjectOptimisticLockingFailureException ex) {
                    log.info("Skipping DB sweep for room {} (id={}); modified concurrently", roomId, dbId);
                    continue;
                }
                if (!closed) {
                    continue;
                }
                Room cached = rooms.get(roomId);
                if (cached != null && Objects.equals(cached.getDbId(), dbId)) {
                    SocketIOClient remaining = getConnectedPlayerByDisconnectedToken(cached);
                    if (remaining != null) {
                        remaining.sendEvent("room_timeout", roomMessage(
                                "Opponent did not reconnect in time. Room closed.",
                                cached.getRoomId(),
                                cached.getPlayerRole(remaining),
                                RoomStatus.ENDED,
                                cached));
                    }
                    cleanupRoom(roomId);
                }
                log.info("DB sweep soft-closed room {} (id={}, reconnect timeout)", roomId, dbId);
            }
        }
    }

    private Room getOrLoadActiveRoom(String roomId) {
        Room cached = rooms.get(roomId);
        if (cached != null) {
            return cached;
        }
        return roomPersistenceService.findActiveByRoomId(roomId)
                .map(room -> {
                    hydratePlayerIdentities(room);
                    cacheRoom(room);
                    return room;
                })
                .orElse(null);
    }

    private void hydratePlayerIdentities(Room room) {
        if (room == null || authService == null) {
            return;
        }
        List<UUID> ids = new ArrayList<>(2);
        if (room.getPlayerXUserId() != null) {
            ids.add(room.getPlayerXUserId());
        }
        if (room.getPlayerOUserId() != null) {
            ids.add(room.getPlayerOUserId());
        }
        if (ids.isEmpty()) {
            return;
        }
        Map<UUID, UserEntity> users = authService.findUsersByIds(ids);
        if (room.getPlayerXUserId() != null) {
            UserEntity userX = users.get(room.getPlayerXUserId());
            if (userX != null) {
                room.setPlayerXDisplayName(userX.getDisplayName());
                room.setPlayerXAvatarUrl(userX.getAvatarUrl());
            }
        }
        if (room.getPlayerOUserId() != null) {
            UserEntity userO = users.get(room.getPlayerOUserId());
            if (userO != null) {
                room.setPlayerODisplayName(userO.getDisplayName());
                room.setPlayerOAvatarUrl(userO.getAvatarUrl());
            }
        }
    }

    private AuthenticatedSocketUser getAuthenticatedUser(SocketIOClient client) {
        return socketAuthRegistry != null ? socketAuthRegistry.getUser(client).orElse(null) : null;
    }

    private void cacheRoom(Room room) {
        rooms.put(room.getRoomId(), room);
    }

    private void persistRoom(Room room) {
        Room updated = roomPersistenceService.saveRoom(room);
        room.setGameResult(updated.getGameResult());
        room.setStatus(updated.getStatus());
        room.setVersion(updated.getVersion());
        cacheRoom(room);
    }

    private void persistRoomSafely(Room room, String context) {
        try {
            persistRoom(room);
        } catch (Exception ex) {
            log.error("Failed to persist room {} ({}); in-memory session bindings retained",
                    room.getRoomId(), context, ex);
        }
    }

    private Room bindPlayerAndFinalizeReconnect(SocketIOClient client, Room room, String roomId, String role) {
        if ("X".equals(role)) {
            if (room.getPlayer1() != null
                    && !room.getPlayer1().getSessionId().equals(client.getSessionId())) {
                playerToRoom.remove(room.getPlayer1().getSessionId());
            }
            room.setPlayer1(client);
        } else {
            if (room.getPlayer2() != null
                    && !room.getPlayer2().getSessionId().equals(client.getSessionId())) {
                playerToRoom.remove(room.getPlayer2().getSessionId());
            }
            room.setPlayer2(client);
        }
        return finalizeReconnect(client, room, roomId);
    }

    private Room tryReconnectToOpenSlot(SocketIOClient client, Room room, String roomId, String role) {
        if (room.containsPlayer(client)) {
            return room;
        }
        boolean slotOpen = "X".equals(role)
                ? (room.getPlayer1() == null || !room.getPlayer1().isChannelOpen())
                : (room.getPlayer2() == null || !room.getPlayer2().isChannelOpen());
        if (!slotOpen) {
            log.warn("Seat {} is not open for reconnect in room {}", role, roomId);
            return null;
        }
        return bindPlayerAndFinalizeReconnect(client, room, roomId, role);
    }

    private Room finalizeReconnect(SocketIOClient client, Room room, String roomId) {
        UUID sessionId = client.getSessionId();
        playerToRoom.put(sessionId, roomId);
        client.joinRoom(roomId);
        room.setDisconnectedPlayerToken(null);
        room.setDisconnectTime(null);
        if (room.getGameResult() == null) {
            room.setStatus(RoomStatus.IN_PROGRESS);
        }
        room.updateActivity();
        persistRoomSafely(room, "reconnect");

        StateMessage currentStateMessage = StateMessage.fromGame(room.getGame());
        for (SocketIOClient roomClient : server.getRoomOperations(roomId).getClients()) {
            String role = room.getPlayerRole(roomClient);
            roomClient.sendEvent("player_reconnected", roomMessage(
                    "Player reconnected. Game resumed.",
                    roomId,
                    role,
                    RoomStatus.IN_PROGRESS,
                    room));
            roomClient.sendEvent("state_update", currentStateMessage);
        }
        log.info("Player {} reconnected to room {}", sessionId, roomId);
        maybeScheduleAiTurn(room);
        return room;
    }

    private RoomMessage roomMessage(String message, String roomId, String role,
            RoomStatus status, Room room) {
        String token = role != null ? stringifyToken(room.getPlayerTokenForRole(role)) : null;
        return new RoomMessage(
                MessageType.SERVER,
                message,
                roomId,
                role,
                status,
                token,
                room.getGameMode(),
                room.getAiDifficulty(),
                room.getAiRole(),
                room.buildRoomPlayers());
    }

    private static String stringifyToken(UUID token) {
        return token != null ? token.toString() : null;
    }

    private SocketIOClient getConnectedPlayer(Room room, UUID disconnectedSessionId) {
        if (room.getPlayer1() != null && !room.getPlayer1().getSessionId().equals(disconnectedSessionId)) {
            return room.getPlayer1();
        }
        if (room.getPlayer2() != null && !room.getPlayer2().getSessionId().equals(disconnectedSessionId)) {
            return room.getPlayer2();
        }
        return null;
    }

    private SocketIOClient getConnectedPlayerByDisconnectedToken(Room room) {
        UUID disconnected = room.getDisconnectedPlayerToken();
        if (disconnected == null) {
            return null;
        }
        if (disconnected.equals(room.getPlayerXToken())) {
            return room.getPlayer2();
        }
        if (disconnected.equals(room.getPlayerOToken())) {
            return room.getPlayer1();
        }
        return null;
    }

    private void detachSockets(Room room, String roomId) {
        if (room.getPlayer1() != null) {
            room.getPlayer1().leaveRoom(roomId);
            playerToRoom.remove(room.getPlayer1().getSessionId());
        }
        if (room.getPlayer2() != null) {
            room.getPlayer2().leaveRoom(roomId);
            playerToRoom.remove(room.getPlayer2().getSessionId());
        }
    }

    private void notifyRoomClosed(Room room, SocketIOClient leaver, String reason) {
        String roomId = room.getRoomId();
        SocketIOClient other = room.getOtherPlayer(leaver);
        if (other != null) {
            other.sendEvent("room_closed", new RoomClosedMessage(
                    MessageType.SERVER, "Opponent left. Room closed.", roomId, reason));
        }
        leaver.sendEvent("room_closed", new RoomClosedMessage(
                MessageType.SERVER, "You left the room.", roomId, "self_left"));
    }

    private String findRoomIdByPlayerSession(UUID sessionId) {
        for (Map.Entry<String, Room> entry : rooms.entrySet()) {
            Room room = entry.getValue();
            if (room.getPlayer1() != null && room.getPlayer1().getSessionId().equals(sessionId)) {
                return entry.getKey();
            }
            if (room.getPlayer2() != null && room.getPlayer2().getSessionId().equals(sessionId)) {
                return entry.getKey();
            }
        }
        return null;
    }

}
