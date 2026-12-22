package com.uttt.utttapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.corundumstudio.socketio.BroadcastOperations;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uttt.utttapi.auth.AuthException;
import com.uttt.utttapi.auth.AuthService;
import com.uttt.utttapi.auth.AuthenticatedSocketUser;
import com.uttt.utttapi.auth.SocketAuthRegistry;
import com.uttt.utttapi.match.MatchHistoryService;
import com.uttt.utttapi.messages.MessageType;
import com.uttt.utttapi.messages.serverMessages.RoomMessage;
import com.uttt.utttapi.messages.serverMessages.RoomPlayersUpdatedMessage;
import com.uttt.utttapi.persistence.RoomEntity;
import com.uttt.utttapi.persistence.RoomMapper;
import com.uttt.utttapi.persistence.RoomPersistenceService;
import com.uttt.utttapi.room.RecordStatus;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.room.RoomStatus;

class RoomServiceAuthTest {

    private SocketIOServer server;
    private RoomPersistenceService persistenceService;
    private RoomIdGenerator roomIdGenerator;
    private AiTurnScheduler aiTurnScheduler;
    private RoomMapper roomMapper;
    private SocketAuthRegistry socketAuthRegistry;
    private AuthService authService;
    private MatchHistoryService matchHistoryService;
    private RoomService roomService;

    private final Map<String, List<SocketIOClient>> roomClients = new ConcurrentHashMap<>();
    private final Map<Long, RoomEntity> dbStore = new ConcurrentHashMap<>();
    private final AtomicLong idSeq = new AtomicLong(1);
    private final AtomicLong roomCodeSeq = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        server = mock(SocketIOServer.class);
        persistenceService = mock(RoomPersistenceService.class);
        roomIdGenerator = mock(RoomIdGenerator.class);
        roomMapper = new RoomMapper();
        aiTurnScheduler = new AiTurnScheduler();
        socketAuthRegistry = new SocketAuthRegistry();
        authService = mock(AuthService.class);
        matchHistoryService = mock(MatchHistoryService.class);

        when(roomIdGenerator.generateCandidate())
                .thenAnswer(inv -> String.format("AU%04d", roomCodeSeq.getAndIncrement()));

        when(server.getRoomOperations(anyString())).thenAnswer(inv -> {
            String roomId = inv.getArgument(0);
            BroadcastOperations ops = mock(BroadcastOperations.class);
            when(ops.getClients()).thenAnswer(cInv -> List.copyOf(roomClients.getOrDefault(roomId, List.of())));
            return ops;
        });

        when(persistenceService.insertNewRoom(anyString(), any(), any())).thenAnswer(inv -> {
            RoomEntity entity = roomMapper.toNewEntity(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2));
            entity.setId(idSeq.getAndIncrement());
            dbStore.put(entity.getId(), entity);
            return entity;
        });

        when(persistenceService.insertNewRoom(anyString(), any())).thenAnswer(inv -> {
            RoomEntity entity = roomMapper.toNewEntity(inv.getArgument(0), inv.getArgument(1));
            entity.setId(idSeq.getAndIncrement());
            dbStore.put(entity.getId(), entity);
            return entity;
        });

        when(persistenceService.saveRoom(any(Room.class))).thenAnswer(inv -> {
            Room room = inv.getArgument(0);
            RoomEntity entity = dbStore.get(room.getDbId());
            roomMapper.syncToEntity(room, entity);
            return roomMapper.toRoom(entity);
        });

        when(persistenceService.findActiveByRoomId(anyString())).thenAnswer(inv -> {
            String rid = inv.getArgument(0);
            return dbStore.values().stream()
                    .filter(e -> rid.equals(e.getRoomId()) && e.getRecordStatus() == RecordStatus.ACTIVE)
                    .findFirst()
                    .map(roomMapper::toRoom);
        });

        roomService = new RoomService(
                server, persistenceService, roomMapper, roomIdGenerator, aiTurnScheduler,
                socketAuthRegistry, authService, matchHistoryService);
    }

    @AfterEach
    void tearDown() {
        aiTurnScheduler.shutdown();
    }

    private SocketIOClient mockClient() {
        SocketIOClient client = mock(SocketIOClient.class);
        UUID sessionId = UUID.randomUUID();
        when(client.getSessionId()).thenReturn(sessionId);
        when(client.isChannelOpen()).thenReturn(true);
        doAnswer(inv -> {
            String rid = inv.getArgument(0);
            roomClients.computeIfAbsent(rid, k -> new CopyOnWriteArrayList<>()).add(client);
            return null;
        }).when(client).joinRoom(anyString());
        doAnswer(inv -> {
            String rid = inv.getArgument(0);
            List<SocketIOClient> list = roomClients.get(rid);
            if (list != null) {
                list.remove(client);
            }
            return null;
        }).when(client).leaveRoom(anyString());
        return client;
    }

    @Test
    void rejectsSameSignedInAccountJoiningOwnRoomButAllowsGuestOrOtherAccount() {
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        SocketIOClient aliceTab1 = mockClient();
        SocketIOClient aliceTab2 = mockClient();
        SocketIOClient bobClient = mockClient();

        socketAuthRegistry.bind(aliceTab1, new AuthenticatedSocketUser(aliceId, UUID.randomUUID(), "Alice", "https://example.com/a.png"));
        socketAuthRegistry.bind(aliceTab2, new AuthenticatedSocketUser(aliceId, UUID.randomUUID(), "Alice", "https://example.com/a.png"));
        socketAuthRegistry.bind(bobClient, new AuthenticatedSocketUser(bobId, UUID.randomUUID(), "Bob", null));

        Room room = roomService.createRoomAndJoinCreator(aliceTab1);
        assertEquals(aliceId, room.getPlayerXUserId());
        assertEquals("Alice", room.getPlayerXDisplayName());

        AuthException ex = assertThrows(AuthException.class, () -> roomService.joinRoom(room.getRoomId(), aliceTab2));
        assertEquals("SELF_JOIN_NOT_ALLOWED", ex.getCode());

        Room joined = roomService.joinRoom(room.getRoomId(), bobClient);
        assertNotNull(joined);
        assertEquals(bobId, joined.getPlayerOUserId());
        assertEquals("Bob", joined.getPlayerODisplayName());
        assertEquals(RoomStatus.IN_PROGRESS, joined.getStatus());
    }

    @Test
    void rejectsReconnectByDifferentSignedInUser() {
        UUID aliceId = UUID.randomUUID();
        UUID eveId = UUID.randomUUID();
        SocketIOClient alice = mockClient();
        SocketIOClient guestO = mockClient();
        SocketIOClient eve = mockClient();

        socketAuthRegistry.bind(alice, new AuthenticatedSocketUser(aliceId, UUID.randomUUID(), "Alice", null));
        socketAuthRegistry.bind(eve, new AuthenticatedSocketUser(eveId, UUID.randomUUID(), "Eve", null));

        Room room = roomService.createRoomAndJoinCreator(alice);
        roomService.joinRoom(room.getRoomId(), guestO);
        String aliceToken = room.getPlayerXToken().toString();
        roomService.handleDisconnect(alice);

        assertNull(roomService.handleReconnect(eve, room.getRoomId(), aliceToken));

        // Unauthenticated guest with a leaked token must also be rejected for an account-bound seat
        SocketIOClient guestIntruder = mockClient();
        assertNull(roomService.handleReconnect(guestIntruder, room.getRoomId(), aliceToken));

        SocketIOClient aliceReconnected = mockClient();
        socketAuthRegistry.bind(aliceReconnected, new AuthenticatedSocketUser(aliceId, UUID.randomUUID(), "Alice New", null));
        Room restored = roomService.handleReconnect(aliceReconnected, room.getRoomId(), aliceToken);
        assertNotNull(restored);
        assertEquals("Alice New", restored.getPlayerXDisplayName());
    }

    @Test
    void rejectsReconnectWhenClientIsAlreadyInAnotherRoom() {
        SocketIOClient p1 = mockClient();
        SocketIOClient p2 = mockClient();
        Room roomA = roomService.createRoomAndJoinCreator(p1);
        roomService.joinRoom(roomA.getRoomId(), p2);
        String p2Token = roomA.getPlayerOToken().toString();
        roomService.handleDisconnect(p2);

        // New client already creates/joins Room B -> cannot silently hijack Room A without leaving Room B
        SocketIOClient activeInRoomB = mockClient();
        Room roomB = roomService.createRoomAndJoinCreator(activeInRoomB);
        assertNull(roomService.handleReconnect(activeInRoomB, roomA.getRoomId(), p2Token));
        assertTrue(roomService.isSessionInRoom(roomB.getRoomId(), activeInRoomB.getSessionId()));
    }

    @Test
    void displayNameUpdateBroadcastsRoomPlayersUpdatedAndSerializesExpectedJson() throws Exception {
        UUID aliceId = UUID.randomUUID();
        SocketIOClient alice = mockClient();
        SocketIOClient guest = mockClient();

        socketAuthRegistry.bind(alice, new AuthenticatedSocketUser(aliceId, UUID.randomUUID(), "Alice", "https://example.com/a.png"));
        Room room = roomService.createRoomAndJoinCreator(alice);
        roomService.joinRoom(room.getRoomId(), guest);

        roomService.onUserDisplayNameUpdated(aliceId, "Grandmaster Alice");

        assertEquals("Grandmaster Alice", room.getPlayerXDisplayName());
        verify(alice, times(1)).sendEvent(eq("room_players_updated"), any(RoomPlayersUpdatedMessage.class));
        verify(guest, times(1)).sendEvent(eq("room_players_updated"), any(RoomPlayersUpdatedMessage.class));

        RoomMessage msg = new RoomMessage(
                MessageType.SERVER, "ok", room.getRoomId(), "X", RoomStatus.IN_PROGRESS,
                null, room.getGameMode(), null, null, room.buildRoomPlayers());
        ObjectMapper mapper = new ObjectMapper();
        JsonNode json = mapper.readTree(mapper.writeValueAsString(msg));
        assertEquals("Grandmaster Alice", json.path("players").path("X").path("displayName").asText());
        assertFalse(json.path("players").path("X").path("isGuest").asBoolean());
        assertFalse(json.path("players").path("X").path("isAi").asBoolean());
        assertEquals("Guest", json.path("players").path("O").path("displayName").asText());
        assertTrue(json.path("players").path("O").path("isGuest").asBoolean());
    }
}
