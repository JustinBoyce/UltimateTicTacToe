package com.uttt.utttapi;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.corundumstudio.socketio.AuthTokenResult;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.corundumstudio.socketio.SocketIONamespace;
import com.corundumstudio.socketio.listener.ConnectListener;
import com.corundumstudio.socketio.listener.DataListener;
import com.corundumstudio.socketio.listener.DisconnectListener;
import com.corundumstudio.socketio.namespace.Namespace;
import com.uttt.utttapi.auth.AuthException;
import com.uttt.utttapi.auth.AuthProperties;
import com.uttt.utttapi.auth.AuthRateLimiter;
import com.uttt.utttapi.auth.AuthService;
import com.uttt.utttapi.auth.AuthUserDto;
import com.uttt.utttapi.auth.AuthenticatedSocketUser;
import com.uttt.utttapi.auth.SocketAuthRegistry;
import com.uttt.utttapi.config.DebugProperties;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.match.AccountSummaryDto;
import com.uttt.utttapi.match.MatchHistoryService;
import com.uttt.utttapi.messages.Message;
import com.uttt.utttapi.messages.MessageType;
import com.uttt.utttapi.messages.clientMessages.AccountSummaryRequest;
import com.uttt.utttapi.messages.clientMessages.AuthDevLoginRequest;
import com.uttt.utttapi.messages.clientMessages.AuthGoogleRequest;
import com.uttt.utttapi.messages.clientMessages.AuthResumeRequest;
import com.uttt.utttapi.messages.clientMessages.CreateAiRoom;
import com.uttt.utttapi.messages.clientMessages.MoveMade;
import com.uttt.utttapi.messages.clientMessages.UpdateProfileRequest;
import com.uttt.utttapi.messages.serverMessages.AuthErrorMessage;
import com.uttt.utttapi.messages.serverMessages.AuthStateMessage;
import com.uttt.utttapi.messages.serverMessages.RoomMessage;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.service.RoomService;
import com.uttt.utttapi.service.SocketService;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
public class SocketListener {

    private static final String ATTR_INITIAL_AUTH_STATE = "uttt.initialAuthState";
    private static final String ATTR_INITIAL_AUTH_ERROR = "uttt.initialAuthError";
    private static final String ATTR_GOOGLE_NONCE = "uttt.googleNonce";

    private static final String RATE_LIMIT_ERROR_MSG = "Too many requests. Please slow down and try again.";

    private final SocketIOServer server;
    private final SocketService socketService;
    private final RoomService roomService;
    private final AuthService authService;
    private final SocketAuthRegistry socketAuthRegistry;
    private final MatchHistoryService matchHistoryService;
    private final AuthRateLimiter authRateLimiter;
    private final DebugProperties debugProperties;
    private final ExecutorService authExecutor;

    SocketListener(
            SocketIOServer server,
            SocketService socketService,
            RoomService roomService,
            AuthService authService,
            SocketAuthRegistry socketAuthRegistry,
            MatchHistoryService matchHistoryService,
            AuthProperties authProperties,
            AuthRateLimiter authRateLimiter) {
        this(server, socketService, roomService, authService, socketAuthRegistry,
                matchHistoryService, authProperties, authRateLimiter, new DebugProperties(false, null));
    }

    @Autowired
    public SocketListener(
            SocketIOServer server,
            SocketService socketService,
            RoomService roomService,
            AuthService authService,
            SocketAuthRegistry socketAuthRegistry,
            MatchHistoryService matchHistoryService,
            AuthProperties authProperties,
            AuthRateLimiter authRateLimiter,
            DebugProperties debugProperties) {
        this.server = server;
        this.socketService = socketService;
        this.roomService = roomService;
        this.authService = authService;
        this.socketAuthRegistry = socketAuthRegistry;
        this.matchHistoryService = matchHistoryService;
        this.authRateLimiter = authRateLimiter;
        this.debugProperties = debugProperties != null ? debugProperties : new DebugProperties(false, null);
        this.authExecutor = new ThreadPoolExecutor(
                4,
                4,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(authProperties.getAuthQueueCapacity()),
                r -> {
                    Thread t = new Thread(r, "uttt-auth-worker");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());

        SocketIONamespace defaultNs = this.server.getNamespace(Namespace.DEFAULT_NAME);
        if (defaultNs != null) {
            defaultNs.addAuthTokenListener(this::onHandshakeAuthToken);
        }

        this.server.addConnectListener(onConnected());
        this.server.addDisconnectListener(onDisconnected());
        this.server.addEventListener("auth_resume", AuthResumeRequest.class, onAuthResume());
        this.server.addEventListener("auth_google", AuthGoogleRequest.class, onAuthGoogle());
        this.server.addEventListener("auth_logout", Message.class, onAuthLogout());
        this.server.addEventListener("update_profile", UpdateProfileRequest.class, onUpdateProfile());
        this.server.addEventListener("get_account_summary", AccountSummaryRequest.class, onGetAccountSummary());
        if (this.authService.isDevLoginEnabled()) {
            log.warn("Dev login socket event (auth_dev_login) is ENABLED — non-production use only");
            this.server.addEventListener("auth_dev_login", AuthDevLoginRequest.class, onAuthDevLogin());
        }

        this.server.addEventListener("create_room", Message.class, onCreateRoom());
        this.server.addEventListener("create_ai_room", CreateAiRoom.class, onCreateAiRoom());
        this.server.addEventListener("join_room", Message.class, onJoinRoom());
        this.server.addEventListener("reconnect_to_room", Message.class, onReconnectToRoom());
        this.server.addEventListener("send_message", Message.class, onChatReceived());
        this.server.addEventListener("move_made", MoveMade.class, onMoveMade());
        this.server.addEventListener("reset_board", Message.class, onResetBoard());
        if (this.debugProperties.isAlmostWonEnabled()) {
            log.warn("Debug socket event (set_almost_won) is ENABLED — non-production use only");
            this.server.addEventListener("set_almost_won", Message.class, onSetAlmostWon());
        }
        this.server.addEventListener("leave_room", Message.class, onLeaveRoom());
    }

    @PreDestroy
    public void shutdown() {
        authExecutor.shutdownNow();
    }

    private AuthTokenResult onHandshakeAuthToken(Object authData, SocketIOClient client) {
        String sessionToken = extractSessionToken(authData);
        if (sessionToken != null) {
            if (!authRateLimiter.allowAuthAttempt(client)) {
                log.warn("Rate-limited handshake session validation for client {}", client.getSessionId());
                client.set(ATTR_INITIAL_AUTH_ERROR,
                        new AuthErrorMessage("RATE_LIMITED",
                                "Too many authentication attempts. Please wait a moment and try again."));
                client.set(ATTR_INITIAL_AUTH_STATE,
                        AuthStateMessage.guest(authService.isGoogleConfigured(), ensureGoogleNonce(client)));
                return AuthTokenResult.AuthTokenResultSuccess;
            }
            try {
                Optional<AuthService.ValidatedSession> validated = authService.validateSessionToken(sessionToken);
                if (validated.isPresent()) {
                    AuthService.ValidatedSession session = validated.get();
                    socketAuthRegistry.bind(client, session.toSocketUser());
                    client.del(ATTR_GOOGLE_NONCE);
                    client.set(ATTR_INITIAL_AUTH_STATE,
                            AuthStateMessage.restored(session.user(), authService.isGoogleConfigured()));
                } else {
                    client.set(ATTR_INITIAL_AUTH_STATE,
                            AuthStateMessage.sessionExpired(
                                    authService.isGoogleConfigured(), ensureGoogleNonce(client)));
                }
            } catch (Exception ex) {
                log.error("Failed to validate handshake session token for client {}", client.getSessionId(), ex);
                client.set(ATTR_INITIAL_AUTH_STATE,
                        AuthStateMessage.guest(authService.isGoogleConfigured(), ensureGoogleNonce(client)));
            }
        }
        return AuthTokenResult.AuthTokenResultSuccess;
    }

    DataListener<AuthResumeRequest> onAuthResume() {
        return (senderClient, data, ackSender) -> {
            AuthErrorMessage initialAuthError = senderClient.get(ATTR_INITIAL_AUTH_ERROR);
            senderClient.del(ATTR_INITIAL_AUTH_ERROR);
            AuthStateMessage initialAuth = senderClient.get(ATTR_INITIAL_AUTH_STATE);
            senderClient.del(ATTR_INITIAL_AUTH_STATE);
            if (initialAuthError != null) {
                senderClient.sendEvent("auth_error", initialAuthError);
                if (initialAuth != null) {
                    senderClient.sendEvent("auth_state", initialAuth);
                }
                return;
            }
            if (initialAuth != null) {
                senderClient.sendEvent("auth_state", initialAuth);
                return;
            }

            Optional<AuthenticatedSocketUser> bound = socketAuthRegistry.getUser(senderClient);
            if (bound.isPresent()) {
                if (!authRateLimiter.allowAccountAction(senderClient)) {
                    senderClient.sendEvent("auth_error",
                            new AuthErrorMessage("RATE_LIMITED",
                                    "Too many authentication attempts. Please wait a moment and try again."));
                    return;
                }
                AuthUserDto userDto = authService.findUserDto(bound.get().userId())
                        .orElse(new AuthUserDto(
                                bound.get().userId().toString(),
                                bound.get().displayName(),
                                bound.get().avatarUrl(),
                                null,
                                null));
                senderClient.sendEvent("auth_state",
                        AuthStateMessage.restored(userDto, authService.isGoogleConfigured()));
                return;
            }

            String token = data != null ? data.getSessionToken() : null;
            if (token != null && !token.isBlank()) {
                if (roomService.isClientInAnyRoom(senderClient.getSessionId())) {
                    senderClient.sendEvent("auth_error",
                            new AuthErrorMessage("IN_ACTIVE_ROOM", "Leave your current room before signing in"));
                    return;
                }
                if (!authRateLimiter.allowAuthAttempt(senderClient)) {
                    senderClient.sendEvent("auth_error",
                            new AuthErrorMessage("RATE_LIMITED",
                                    "Too many authentication attempts. Please wait a moment and try again."));
                    return;
                }
                Optional<AuthService.ValidatedSession> validated = authService.validateSessionToken(token);
                if (validated.isPresent()) {
                    AuthService.ValidatedSession session = validated.get();
                    socketAuthRegistry.bind(senderClient, session.toSocketUser());
                    senderClient.del(ATTR_GOOGLE_NONCE);
                    senderClient.sendEvent("auth_state",
                            AuthStateMessage.restored(session.user(), authService.isGoogleConfigured()));
                } else {
                    senderClient.sendEvent("auth_state",
                            AuthStateMessage.sessionExpired(
                                    authService.isGoogleConfigured(), ensureGoogleNonce(senderClient)));
                }
                return;
            }

            senderClient.sendEvent("auth_state",
                    AuthStateMessage.guest(authService.isGoogleConfigured(), ensureGoogleNonce(senderClient)));
        };
    }

    DataListener<AuthGoogleRequest> onAuthGoogle() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowAuthAttempt(senderClient)) {
                log.warn("Rate-limited auth_google attempt for client {}", senderClient.getSessionId());
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("RATE_LIMITED",
                                "Too many sign-in attempts. Please wait a moment and try again."));
                return;
            }
            if (roomService.isClientInAnyRoom(senderClient.getSessionId())) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("IN_ACTIVE_ROOM", "Leave your current room before signing in"));
                return;
            }
            String expectedNonce = null;
            if (authService.isGoogleConfigured()) {
                expectedNonce = senderClient.get(ATTR_GOOGLE_NONCE);
                if (expectedNonce == null || expectedNonce.isBlank()) {
                    if (socketAuthRegistry.getUser(senderClient).isPresent()) {
                        senderClient.sendEvent("auth_error",
                                new AuthErrorMessage("ALREADY_AUTHENTICATED",
                                        "Sign out before signing in with another account"));
                        return;
                    }
                    String freshNonce = rotateGoogleNonce(senderClient);
                    senderClient.sendEvent("auth_state",
                            AuthStateMessage.guest(true, freshNonce));
                    senderClient.sendEvent("auth_error",
                            new AuthErrorMessage("INVALID_NONCE",
                                    "Sign-in session refreshed. Please try signing in again."));
                    return;
                }
            }
            String idToken = data != null ? data.getIdToken() : null;
            String nonceForRequest = expectedNonce;
            try {
                authExecutor.execute(() -> handleGoogleSignInAsync(senderClient, idToken, nonceForRequest));
            } catch (RejectedExecutionException ex) {
                log.warn("Rejected auth_google request for client {} because auth queue is full",
                        senderClient.getSessionId());
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("AUTH_BUSY",
                                "Authentication service is temporarily busy. Please try again shortly."));
            }
        };
    }

    private void handleGoogleSignInAsync(SocketIOClient client, String idToken, String expectedNonce) {
        try {
            AuthService.SignInResult result = authService.signInWithGoogle(idToken, expectedNonce);
            if (!client.isChannelOpen()) {
                authService.revokeSession(result.authSessionId());
                return;
            }
            if (roomService.isClientInAnyRoom(client.getSessionId())) {
                authService.revokeSession(result.authSessionId());
                client.sendEvent("auth_error",
                        new AuthErrorMessage("IN_ACTIVE_ROOM", "Leave your current room before signing in"));
                return;
            }
            client.del(ATTR_GOOGLE_NONCE);
            AuthenticatedSocketUser previous = socketAuthRegistry.unbind(client);
            if (previous != null) {
                authService.revokeSession(previous.authSessionId());
            }
            socketAuthRegistry.bind(client, toSocketUser(result));
            client.sendEvent("auth_state",
                    AuthStateMessage.signedIn(result.user(), result.rawSessionToken(), authService.isGoogleConfigured()));
            log.info("Client {} signed in with Google as user {}", client.getSessionId(), result.user().getId());
        } catch (AuthException ex) {
            log.warn("Google sign-in failed for client {}: {} ({})",
                    client.getSessionId(), ex.getCode(), ex.getMessage());
            if (client.isChannelOpen()) {
                client.sendEvent("auth_error", new AuthErrorMessage(ex.getCode(), ex.getMessage()));
            }
        } catch (Exception ex) {
            log.error("Unexpected error during Google sign-in for client {}", client.getSessionId(), ex);
            if (client.isChannelOpen()) {
                client.sendEvent("auth_error",
                        new AuthErrorMessage("AUTH_FAILED", "Sign-in failed. Please try again."));
            }
        }
    }

    private DataListener<AuthDevLoginRequest> onAuthDevLogin() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowAuthAttempt(senderClient)) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("RATE_LIMITED",
                                "Too many sign-in attempts. Please wait a moment and try again."));
                return;
            }
            if (roomService.isClientInAnyRoom(senderClient.getSessionId())) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("IN_ACTIVE_ROOM", "Leave your current room before signing in"));
                return;
            }
            try {
                AuthService.SignInResult result = authService.signInDev(
                        data != null ? data.getSubject() : null,
                        data != null ? data.getDisplayName() : null,
                        data != null ? data.getEmail() : null,
                        data != null ? data.getAvatarUrl() : null);
                senderClient.del(ATTR_GOOGLE_NONCE);
                AuthenticatedSocketUser previous = socketAuthRegistry.unbind(senderClient);
                if (previous != null) {
                    authService.revokeSession(previous.authSessionId());
                }
                socketAuthRegistry.bind(senderClient, toSocketUser(result));
                senderClient.sendEvent("auth_state",
                        AuthStateMessage.signedIn(result.user(), result.rawSessionToken(), authService.isGoogleConfigured()));
            } catch (AuthException ex) {
                senderClient.sendEvent("auth_error", new AuthErrorMessage(ex.getCode(), ex.getMessage()));
            }
        };
    }

    private DataListener<Message> onAuthLogout() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowAccountAction(senderClient)) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("RATE_LIMITED",
                                "Too many requests. Please wait a moment and try again."));
                return;
            }
            if (roomService.isClientInAnyRoom(senderClient.getSessionId())) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("IN_ACTIVE_ROOM", "Leave your current room before signing out"));
                return;
            }
            AuthenticatedSocketUser removed = socketAuthRegistry.unbind(senderClient);
            if (removed != null) {
                authService.revokeSession(removed.authSessionId());
                log.info("Client {} signed out (user {})", senderClient.getSessionId(), removed.userId());
            }
            senderClient.sendEvent("auth_state",
                    AuthStateMessage.signedOut(authService.isGoogleConfigured(), rotateGoogleNonce(senderClient)));
        };
    }

    private DataListener<UpdateProfileRequest> onUpdateProfile() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowAccountAction(senderClient)) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("RATE_LIMITED",
                                "Too many profile updates. Please wait a moment and try again."));
                return;
            }
            Optional<AuthenticatedSocketUser> authUserOpt = socketAuthRegistry.getUser(senderClient);
            if (authUserOpt.isEmpty()) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("UNAUTHENTICATED", "Sign in to update your profile"));
                return;
            }
            UUID userId = authUserOpt.get().userId();
            try {
                AuthUserDto updated = authService.updateDisplayName(
                        userId, data != null ? data.getDisplayName() : null);
                List<SocketIOClient> userSockets = socketAuthRegistry.updateDisplayNameForUser(
                        userId, updated.getDisplayName());
                AuthStateMessage msg = AuthStateMessage.profileUpdated(updated, authService.isGoogleConfigured());
                for (SocketIOClient userSocket : userSockets) {
                    userSocket.sendEvent("auth_state", msg);
                }
                roomService.onUserDisplayNameUpdated(userId, updated.getDisplayName());
            } catch (AuthException ex) {
                senderClient.sendEvent("auth_error", new AuthErrorMessage(ex.getCode(), ex.getMessage()));
            } catch (Exception ex) {
                log.error("Failed to update display name for user {}", userId, ex);
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("PROFILE_UPDATE_FAILED", "Failed to update display name"));
            }
        };
    }

    private DataListener<AccountSummaryRequest> onGetAccountSummary() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowAccountAction(senderClient)) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("RATE_LIMITED",
                                "Too many requests. Please wait a moment and try again."));
                return;
            }
            Optional<AuthenticatedSocketUser> authUserOpt = socketAuthRegistry.getUser(senderClient);
            if (authUserOpt.isEmpty()) {
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("UNAUTHENTICATED", "Sign in to view your account stats"));
                return;
            }
            UUID userId = authUserOpt.get().userId();
            try {
                Integer limit = data != null ? data.getHistoryLimit() : null;
                Integer offset = data != null ? data.getHistoryOffset() : null;
                AccountSummaryDto summary = matchHistoryService.getAccountSummary(userId, limit, offset);
                senderClient.sendEvent("account_summary", summary);
                if (ackSender.isAckRequested()) {
                    ackSender.sendAckData(summary);
                }
            } catch (AuthException ex) {
                senderClient.sendEvent("auth_error", new AuthErrorMessage(ex.getCode(), ex.getMessage()));
            } catch (Exception ex) {
                log.error("Failed to load account summary for user {}", userId, ex);
                senderClient.sendEvent("auth_error",
                        new AuthErrorMessage("ACCOUNT_SUMMARY_FAILED", "Failed to load account stats"));
            }
        };
    }

    DataListener<Message> onChatReceived() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowChatMessage(senderClient)) {
                log.warn("Rate-limited send_message from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            if (data == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Invalid chat message payload"));
                return;
            }
            log.debug("send_message received for room {}", data.getRoom());
            socketService.sendMessage(RoomIdGenerator.normalize(data.getRoom()), "get_message", senderClient, data.getMessage());
        };
    }

    DataListener<MoveMade> onMoveMade() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowGameAction(senderClient)) {
                log.warn("Rate-limited move_made from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            if (data == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Invalid move payload"));
                return;
            }
            log.debug("move_made received: room={}, i={}, j={}", data.getRoom(), data.getI(), data.getJ());
            socketService.moveMade(RoomIdGenerator.normalize(data.getRoom()), "move_made", senderClient, data.getI(), data.getJ());
        };
    }

    DataListener<Message> onResetBoard() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowGameAction(senderClient)) {
                log.warn("Rate-limited reset_board from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            if (data == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Invalid reset payload"));
                return;
            }
            log.debug("reset_board received for room {}", data.getRoom());
            socketService.resetBoard(RoomIdGenerator.normalize(data.getRoom()), "reset_board", senderClient);
        };
    }

    DataListener<Message> onSetAlmostWon() {
        return (senderClient, data, ackSender) -> {
            if (!debugProperties.isAlmostWonEnabled()) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Debug test state is disabled"));
                return;
            }
            if (!authRateLimiter.allowGameAction(senderClient)) {
                log.warn("Rate-limited set_almost_won from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            if (data == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Invalid request payload"));
                return;
            }
            log.debug("set_almost_won received for room {}", data.getRoom());
            socketService.setAlmostWon(RoomIdGenerator.normalize(data.getRoom()), senderClient);
        };
    }

    DataListener<Message> onLeaveRoom() {
        return (senderClient, data, ackSender) -> {
            log.debug("leave_room received for room {}", data != null ? data.getRoom() : null);
            roomService.leaveRoom(senderClient);
        };
    }

    DataListener<Message> onCreateRoom() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowRoomCreate(senderClient)) {
                log.warn("Rate-limited create_room from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            if (data != null && data.getRoom() != null && !data.getRoom().isBlank()) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room ID is assigned by the server"));
                return;
            }

            Room room = roomService.createRoomAndJoinCreator(senderClient);
            if (room != null) {
                String role = room.getPlayerRole(senderClient);
                String token = room.getPlayerXToken() != null ? room.getPlayerXToken().toString() : null;
                senderClient.sendEvent("player_joined", new RoomMessage(
                        MessageType.SERVER,
                        "Room created and joined successfully",
                        room.getRoomId(),
                        role,
                        room.getStatus(),
                        token,
                        GameMode.PVP,
                        null,
                        null,
                        room.buildRoomPlayers()));
                log.info("Room {} created by client {}", room.getRoomId(), senderClient.getSessionId());
            } else {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Failed to create room"));
            }
        };
    }

    DataListener<CreateAiRoom> onCreateAiRoom() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowRoomCreate(senderClient)) {
                log.warn("Rate-limited create_ai_room from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            if (data == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER,
                        "Valid AI difficulty is required (EASY, MEDIUM, or HARD)"));
                return;
            }
            AiDifficulty difficulty = AiDifficulty.fromString(data.getDifficulty());
            if (difficulty == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER,
                        "Valid AI difficulty is required (EASY, MEDIUM, or HARD)"));
                return;
            }
            String rawPreferredRole = data.getPreferredRole();
            String preferredRole = rawPreferredRole != null ? rawPreferredRole.trim() : null;
            if (preferredRole != null && !preferredRole.isEmpty()
                    && !"X".equalsIgnoreCase(preferredRole)
                    && !"O".equalsIgnoreCase(preferredRole)
                    && !"RANDOM".equalsIgnoreCase(preferredRole)) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER,
                        "Preferred role must be X, O, or RANDOM"));
                return;
            }
            Room room = roomService.createAiRoom(senderClient, difficulty, preferredRole);
            if (room == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Failed to create AI room"));
            }
        };
    }

    DataListener<Message> onJoinRoom() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowRoomJoin(senderClient)) {
                log.warn("Rate-limited join_room from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            String roomId = data != null ? data.getRoom() : null;
            if (roomId == null || roomId.isBlank()) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room ID is required"));
                return;
            }

            Room room;
            try {
                room = roomService.joinRoom(RoomIdGenerator.normalize(roomId), senderClient);
            } catch (AuthException ex) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, ex.getMessage()));
                return;
            }
            if (room != null) {
                String role = room.getPlayerRole(senderClient);
                String token = room.getPlayerTokenForRole(role) != null
                        ? room.getPlayerTokenForRole(role).toString()
                        : null;
                senderClient.sendEvent("player_joined", new RoomMessage(
                        MessageType.SERVER,
                        "Joined room successfully",
                        room.getRoomId(),
                        role,
                        room.getStatus(),
                        token,
                        room.getGameMode(),
                        room.getAiDifficulty(),
                        room.getAiRole(),
                        room.buildRoomPlayers()));
                log.info("Client {} joined room {} as {}", senderClient.getSessionId(), room.getRoomId(), role);
            } else {
                senderClient.sendEvent("error", new Message(MessageType.SERVER,
                        "Failed to join room. Room may not exist or be full."));
            }
        };
    }

    DataListener<Message> onReconnectToRoom() {
        return (senderClient, data, ackSender) -> {
            if (!authRateLimiter.allowRoomJoin(senderClient)) {
                log.warn("Rate-limited reconnect_to_room from client {}", senderClient.getSessionId());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, RATE_LIMIT_ERROR_MSG));
                return;
            }
            String roomId = data != null ? data.getRoom() : null;
            if (roomId == null || roomId.isBlank()) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room ID is required"));
                return;
            }

            Room room = roomService.handleReconnect(senderClient, RoomIdGenerator.normalize(roomId), data.getPlayerToken());
            if (room == null) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER,
                        "Failed to reconnect. Room may not exist or token is invalid."));
            } else {
                log.info("Client {} reconnected to room {}", senderClient.getSessionId(), roomId);
            }
        };
    }

    private ConnectListener onConnected() {
        return (client) -> log.info("Socket ID[{}] Connected to socket", client.getSessionId().toString());
    }

    private DisconnectListener onDisconnected() {
        return client -> {
            log.info("Client[{}] - Disconnected from socket", client.getSessionId().toString());
            authRateLimiter.onSocketDisconnected(client.getSessionId());
            socketAuthRegistry.unbind(client);
            roomService.handleDisconnect(client);
        };
    }

    private String ensureGoogleNonce(SocketIOClient client) {
        if (!authService.isGoogleConfigured() || client == null) {
            return null;
        }
        String existing = client.get(ATTR_GOOGLE_NONCE);
        if (existing != null && !existing.isBlank()) {
            return existing;
        }
        return rotateGoogleNonce(client);
    }

    private String rotateGoogleNonce(SocketIOClient client) {
        if (!authService.isGoogleConfigured() || client == null) {
            return null;
        }
        String fresh = authService.generateGoogleNonce();
        client.set(ATTR_GOOGLE_NONCE, fresh);
        return fresh;
    }

    private static AuthenticatedSocketUser toSocketUser(AuthService.SignInResult result) {
        return new AuthenticatedSocketUser(
                UUID.fromString(result.user().getId()),
                result.authSessionId(),
                result.user().getDisplayName(),
                result.user().getAvatarUrl());
    }

    private static String extractSessionToken(Object authData) {
        if (authData instanceof Map<?, ?> map) {
            Object raw = map.get("sessionToken");
            if (raw instanceof String s && !s.isBlank()) {
                return s.trim();
            }
        }
        return null;
    }
}
