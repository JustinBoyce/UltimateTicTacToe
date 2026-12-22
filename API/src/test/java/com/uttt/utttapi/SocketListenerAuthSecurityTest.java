package com.uttt.utttapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;

import com.corundumstudio.socketio.AckRequest;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.uttt.utttapi.auth.AuthProperties;
import com.uttt.utttapi.auth.AuthRateLimiter;
import com.uttt.utttapi.auth.AuthService;
import com.uttt.utttapi.auth.AuthUserDto;
import com.uttt.utttapi.auth.SocketAuthRegistry;
import com.uttt.utttapi.config.DebugProperties;
import com.uttt.utttapi.match.MatchHistoryService;
import com.uttt.utttapi.messages.Message;
import com.uttt.utttapi.messages.clientMessages.AuthGoogleRequest;
import com.uttt.utttapi.messages.clientMessages.AuthResumeRequest;
import com.uttt.utttapi.messages.clientMessages.CreateAiRoom;
import com.uttt.utttapi.messages.clientMessages.MoveMade;
import com.uttt.utttapi.messages.serverMessages.AuthErrorMessage;
import com.uttt.utttapi.messages.serverMessages.AuthStateMessage;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.service.RoomService;
import com.uttt.utttapi.service.SocketService;

class SocketListenerAuthSecurityTest {

    private SocketListener listener;

    @AfterEach
    void tearDown() {
        if (listener != null) {
            listener.shutdown();
        }
    }

    private SocketIOClient mockStatefulClient(String ip) {
        SocketIOClient client = mock(SocketIOClient.class);
        UUID sessionId = UUID.randomUUID();
        Map<String, Object> attrs = new ConcurrentHashMap<>();
        when(client.getSessionId()).thenReturn(sessionId);
        when(client.isChannelOpen()).thenReturn(true);
        when(client.getRemoteAddress()).thenReturn(new InetSocketAddress(ip, 50000));
        when(client.get(anyString())).thenAnswer(inv -> attrs.get(inv.getArgument(0)));
        doAnswer(inv -> {
            attrs.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(client).set(anyString(), any());
        doAnswer(inv -> {
            attrs.remove(inv.getArgument(0));
            return null;
        }).when(client).del(anyString());
        return client;
    }

    private AuthProperties props(int queueCapacity, int perSocketLimit, int perIpLimit) {
        return new AuthProperties(
                "web-client.apps.googleusercontent.com",
                "https://www.googleapis.com/oauth2/v3/certs",
                7,
                30,
                10,
                queueCapacity,
                perSocketLimit,
                perIpLimit,
                false,
                false,
                new MockEnvironment());
    }

    @Test
    void authResumeRejectsTokenBindWhileInActiveRoom() throws Exception {
        SocketIOServer server = mock(SocketIOServer.class);
        SocketService socketService = mock(SocketService.class);
        RoomService roomService = mock(RoomService.class);
        AuthService authService = mock(AuthService.class);
        SocketAuthRegistry registry = new SocketAuthRegistry();
        MatchHistoryService matchHistoryService = mock(MatchHistoryService.class);
        AuthProperties authProperties = props(8, 15, 60);
        AuthRateLimiter rateLimiter = new AuthRateLimiter(authProperties);

        listener = new SocketListener(
                server, socketService, roomService, authService, registry, matchHistoryService, authProperties, rateLimiter);

        SocketIOClient client = mockStatefulClient("127.0.0.1");
        when(roomService.isClientInAnyRoom(client.getSessionId())).thenReturn(true);

        AuthResumeRequest req = new AuthResumeRequest();
        req.setSessionToken("some-valid-session-token");
        listener.onAuthResume().onData(client, req, mock(AckRequest.class));

        verify(authService, never()).validateSessionToken(anyString());
        ArgumentCaptor<AuthErrorMessage> errCaptor = ArgumentCaptor.forClass(AuthErrorMessage.class);
        verify(client).sendEvent(eq("auth_error"), errCaptor.capture());
        assertEquals("IN_ACTIVE_ROOM", errCaptor.getValue().getCode());
    }

    @Test
    void authGoogleEnforcesRateLimitAndRequiresServerIssuedNonce() throws Exception {
        SocketIOServer server = mock(SocketIOServer.class);
        SocketService socketService = mock(SocketService.class);
        RoomService roomService = mock(RoomService.class);
        AuthService authService = mock(AuthService.class);
        when(authService.isGoogleConfigured()).thenReturn(true);
        when(authService.generateGoogleNonce()).thenReturn("nonce-1", "nonce-2");

        SocketAuthRegistry registry = new SocketAuthRegistry();
        MatchHistoryService matchHistoryService = mock(MatchHistoryService.class);
        AuthProperties authProperties = props(8, 2, 10);
        AuthRateLimiter rateLimiter = new AuthRateLimiter(authProperties);

        listener = new SocketListener(
                server, socketService, roomService, authService, registry, matchHistoryService, authProperties, rateLimiter);

        SocketIOClient client = mockStatefulClient("198.51.100.5");

        // 1st attempt without prior auth_resume -> rejected with INVALID_NONCE and issues fresh nonce
        AuthGoogleRequest req = new AuthGoogleRequest();
        req.setIdToken("fake-token");
        listener.onAuthGoogle().onData(client, req, mock(AckRequest.class));

        ArgumentCaptor<AuthErrorMessage> firstErr = ArgumentCaptor.forClass(AuthErrorMessage.class);
        verify(client).sendEvent(eq("auth_error"), firstErr.capture());
        assertEquals("INVALID_NONCE", firstErr.getValue().getCode());

        // 2nd attempt uses the freshly issued nonce and reaches authService.signInWithGoogle(token, nonce)
        CountDownLatch signInCalled = new CountDownLatch(1);
        when(authService.signInWithGoogle(eq("fake-token"), eq("nonce-1"))).thenAnswer(inv -> {
            signInCalled.countDown();
            return new AuthService.SignInResult(
                    new AuthUserDto(UUID.randomUUID().toString(), "Alice", null, "a@example.com", null),
                    UUID.randomUUID(),
                    "raw-session-token");
        });
        listener.onAuthGoogle().onData(client, req, mock(AckRequest.class));
        assertEquals(true, signInCalled.await(3, TimeUnit.SECONDS));

        // 3rd attempt within 1 minute hits per-socket rate limit (2/min)
        listener.onAuthGoogle().onData(client, req, mock(AckRequest.class));
        ArgumentCaptor<AuthErrorMessage> errCaptor = ArgumentCaptor.forClass(AuthErrorMessage.class);
        verify(client, atLeastOnce()).sendEvent(eq("auth_error"), errCaptor.capture());
        assertEquals("RATE_LIMITED", errCaptor.getAllValues().get(errCaptor.getAllValues().size() - 1).getCode());
    }

    @Test
    void authGoogleRejectsWithAuthBusyWhenBoundedQueueIsFull() throws Exception {
        SocketIOServer server = mock(SocketIOServer.class);
        SocketService socketService = mock(SocketService.class);
        RoomService roomService = mock(RoomService.class);
        AuthService authService = mock(AuthService.class);
        when(authService.isGoogleConfigured()).thenReturn(true);
        when(authService.generateGoogleNonce()).thenReturn("nonce-busy");

        CountDownLatch started = new CountDownLatch(4);
        CountDownLatch release = new CountDownLatch(1);
        when(authService.signInWithGoogle(anyString(), anyString())).thenAnswer(inv -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return new AuthService.SignInResult(
                    new AuthUserDto(UUID.randomUUID().toString(), "Alice", null, "a@example.com", null),
                    UUID.randomUUID(),
                    "tok");
        });

        SocketAuthRegistry registry = new SocketAuthRegistry();
        MatchHistoryService matchHistoryService = mock(MatchHistoryService.class);
        // 4 workers + queue capacity 1 => 6th concurrent submission must be rejected with AUTH_BUSY
        AuthProperties authProperties = props(1, 50, 100);
        AuthRateLimiter rateLimiter = new AuthRateLimiter(authProperties);

        listener = new SocketListener(
                server, socketService, roomService, authService, registry, matchHistoryService, authProperties, rateLimiter);

        AuthResumeRequest emptyResume = new AuthResumeRequest();
        AuthGoogleRequest req = new AuthGoogleRequest();
        req.setIdToken("tok");

        SocketIOClient[] clients = new SocketIOClient[6];
        for (int i = 0; i < 6; i++) {
            clients[i] = mockStatefulClient("203.0.113." + (10 + i));
            listener.onAuthResume().onData(clients[i], emptyResume, mock(AckRequest.class));
            ArgumentCaptor<AuthStateMessage> stateCaptor = ArgumentCaptor.forClass(AuthStateMessage.class);
            verify(clients[i]).sendEvent(eq("auth_state"), stateCaptor.capture());
            assertNotNull(stateCaptor.getValue().getGoogleNonce());
        }

        try {
            // Fill 4 worker threads
            for (int i = 0; i < 4; i++) {
                listener.onAuthGoogle().onData(clients[i], req, mock(AckRequest.class));
            }
            assertEquals(true, started.await(3, TimeUnit.SECONDS));

            // Fill the 1 queue slot
            listener.onAuthGoogle().onData(clients[4], req, mock(AckRequest.class));

            // 6th submission overflows queue -> AUTH_BUSY
            listener.onAuthGoogle().onData(clients[5], req, mock(AckRequest.class));
            ArgumentCaptor<AuthErrorMessage> busyCaptor = ArgumentCaptor.forClass(AuthErrorMessage.class);
            verify(clients[5]).sendEvent(eq("auth_error"), busyCaptor.capture());
            assertEquals("AUTH_BUSY", busyCaptor.getValue().getCode());
        } finally {
            release.countDown();
        }
    }

    @Test
    void doesNotRegisterSetAlmostWonListenerWhenDisabled() {
        SocketIOServer server = mock(SocketIOServer.class);
        SocketService socketService = mock(SocketService.class);
        RoomService roomService = mock(RoomService.class);
        AuthService authService = mock(AuthService.class);
        SocketAuthRegistry registry = new SocketAuthRegistry();
        MatchHistoryService matchHistoryService = mock(MatchHistoryService.class);
        AuthProperties authProperties = props(8, 15, 60);
        AuthRateLimiter rateLimiter = new AuthRateLimiter(authProperties);

        listener = new SocketListener(
                server, socketService, roomService, authService, registry, matchHistoryService,
                authProperties, rateLimiter, new DebugProperties(false, new MockEnvironment()));

        verify(server, never()).addEventListener(eq("set_almost_won"), eq(Message.class), any());
    }

    @Test
    void nullPayloadsReturnErrorsWithoutThrowing() throws Exception {
        SocketIOServer server = mock(SocketIOServer.class);
        SocketService socketService = mock(SocketService.class);
        RoomService roomService = mock(RoomService.class);
        AuthService authService = mock(AuthService.class);
        SocketAuthRegistry registry = new SocketAuthRegistry();
        MatchHistoryService matchHistoryService = mock(MatchHistoryService.class);
        AuthProperties authProperties = props(8, 15, 60);
        AuthRateLimiter rateLimiter = new AuthRateLimiter(authProperties);

        listener = new SocketListener(
                server, socketService, roomService, authService, registry, matchHistoryService,
                authProperties, rateLimiter, new DebugProperties(true, new MockEnvironment()));

        SocketIOClient client = mockStatefulClient("198.51.100.20");
        AckRequest ack = mock(AckRequest.class);

        listener.onChatReceived().onData(client, null, ack);
        listener.onMoveMade().onData(client, null, ack);
        listener.onResetBoard().onData(client, null, ack);
        listener.onSetAlmostWon().onData(client, null, ack);
        listener.onCreateAiRoom().onData(client, null, ack);
        listener.onJoinRoom().onData(client, null, ack);
        listener.onReconnectToRoom().onData(client, null, ack);

        verify(socketService, never()).sendMessage(any(), any(), any(), any());
        verify(socketService, never()).moveMade(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
        verify(socketService, never()).resetBoard(any(), any(), any());
        verify(socketService, never()).setAlmostWon(any(), any());
        verify(client, org.mockito.Mockito.times(7)).sendEvent(eq("error"), any(Message.class));

        // Null payload on create_room is allowed (room ID is server-assigned)
        Room room = new Room("AB1234");
        room.setPlayer1(client);
        room.setPlayerXToken(UUID.randomUUID());
        when(roomService.createRoomAndJoinCreator(client)).thenReturn(room);
        listener.onCreateRoom().onData(client, null, ack);
        verify(client).sendEvent(eq("player_joined"), any());
    }

    @Test
    void rateLimitsGameplayAndRoomEvents() throws Exception {
        SocketIOServer server = mock(SocketIOServer.class);
        SocketService socketService = mock(SocketService.class);
        RoomService roomService = mock(RoomService.class);
        AuthService authService = mock(AuthService.class);
        SocketAuthRegistry registry = new SocketAuthRegistry();
        MatchHistoryService matchHistoryService = mock(MatchHistoryService.class);
        AuthProperties authProperties = props(8, 15, 60);
        AuthRateLimiter tightLimiter = new AuthRateLimiter(
                15, 60,
                1, 10, // room_create: 1/min per socket
                1, 10, // room_join: 1/min per socket
                1, 10, // chat: 1/min per socket
                1, 10, // game: 1/min per socket
                false,
                null);

        listener = new SocketListener(
                server, socketService, roomService, authService, registry, matchHistoryService,
                authProperties, tightLimiter, new DebugProperties(false, new MockEnvironment()));

        SocketIOClient client = mockStatefulClient("198.51.100.30");
        AckRequest ack = mock(AckRequest.class);

        // Chat: 1st passes, 2nd rate-limited
        Message chat = new Message();
        chat.setRoom("ABC123");
        chat.setMessage("hi");
        listener.onChatReceived().onData(client, chat, ack);
        listener.onChatReceived().onData(client, chat, ack);
        verify(socketService, org.mockito.Mockito.times(1)).sendMessage(eq("ABC123"), eq("get_message"), eq(client), eq("hi"));

        // Move: 1st passes, 2nd rate-limited
        MoveMade move = new MoveMade();
        move.setRoom("ABC123");
        move.setI(0);
        move.setJ(0);
        listener.onMoveMade().onData(client, move, ack);
        listener.onMoveMade().onData(client, move, ack);
        verify(socketService, org.mockito.Mockito.times(1)).moveMade(eq("ABC123"), eq("move_made"), eq(client), eq(0), eq(0));

        // Join: 1st passes, 2nd rate-limited
        Message join = new Message();
        join.setRoom("ABC123");
        listener.onJoinRoom().onData(client, join, ack);
        listener.onJoinRoom().onData(client, join, ack);
        verify(roomService, org.mockito.Mockito.times(1)).joinRoom(eq("ABC123"), eq(client));

        // Create AI room: 1st passes, 2nd rate-limited
        CreateAiRoom aiReq = new CreateAiRoom();
        aiReq.setDifficulty("EASY");
        listener.onCreateAiRoom().onData(client, aiReq, ack);
        listener.onCreateAiRoom().onData(client, aiReq, ack);
        verify(roomService, org.mockito.Mockito.times(1)).createAiRoom(eq(client), any(), any());
    }
}
