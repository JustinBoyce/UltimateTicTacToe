package com.uttt.utttapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.corundumstudio.socketio.BroadcastOperations;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.messages.serverMessages.RoomMessage;
import com.uttt.utttapi.messages.serverMessages.StateMessage;
import com.uttt.utttapi.persistence.RoomEntity;
import com.uttt.utttapi.persistence.RoomMapper;
import com.uttt.utttapi.persistence.RoomPersistenceService;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.room.RoomStatus;

class RoomServiceAiLifecycleTest {

    private SocketIOServer server;
    private RoomPersistenceService persistenceService;
    private RoomIdGenerator roomIdGenerator;
    private AiTurnScheduler aiTurnScheduler;
    private RoomMapper roomMapper;
    private RoomService roomService;
    private SocketService socketService;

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

        when(roomIdGenerator.generateCandidate())
                .thenAnswer(inv -> String.format("AI%04d", roomCodeSeq.getAndIncrement()));
        when(roomIdGenerator.generateUniqueActiveRoomId())
                .thenAnswer(inv -> String.format("AI%04d", roomCodeSeq.getAndIncrement()));

        when(server.getRoomOperations(anyString())).thenAnswer(inv -> {
            String roomId = inv.getArgument(0);
            BroadcastOperations ops = mock(BroadcastOperations.class);
            when(ops.getClients()).thenAnswer(cInv ->
                    List.copyOf(roomClients.getOrDefault(roomId, List.of())));
            return ops;
        });

        when(persistenceService.insertNewAiRoom(anyString(), any(), anyString(), any(), anyString()))
                .thenAnswer(inv -> {
                    RoomEntity entity = roomMapper.toNewAiEntity(
                            inv.getArgument(0),
                            inv.getArgument(1),
                            inv.getArgument(2),
                            inv.getArgument(3),
                            inv.getArgument(4));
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
                    .filter(e -> rid.equals(e.getRoomId()) && e.getClosedAt() == null)
                    .findFirst()
                    .map(roomMapper::toRoom);
        });

        org.mockito.Mockito.doAnswer(inv -> {
            Room room = inv.getArgument(0);
            GameResult res = inv.getArgument(1);
            RoomEntity entity = dbStore.get(room.getDbId());
            if (entity != null) {
                roomMapper.applySoftClose(entity, entity.getGameResult() != null ? entity.getGameResult() : res);
            }
            return null;
        }).when(persistenceService).softClose(any(Room.class), any(GameResult.class));

        roomService = new RoomService(server, persistenceService, roomMapper, roomIdGenerator, aiTurnScheduler);
        socketService = new SocketService(roomService, server);
    }

    @AfterEach
    void tearDown() {
        aiTurnScheduler.shutdown();
    }

    private SocketIOClient mockClient(List<StateMessage> stateUpdates, List<RoomMessage> roomMessages, CountDownLatch stateLatch) {
        SocketIOClient client = mock(SocketIOClient.class);
        UUID sessionId = UUID.randomUUID();
        when(client.getSessionId()).thenReturn(sessionId);
        when(client.isChannelOpen()).thenReturn(true);

        org.mockito.Mockito.doAnswer(inv -> {
            String rid = inv.getArgument(0);
            roomClients.computeIfAbsent(rid, k -> new CopyOnWriteArrayList<>()).add(client);
            return null;
        }).when(client).joinRoom(anyString());

        org.mockito.Mockito.doAnswer(inv -> {
            String rid = inv.getArgument(0);
            List<SocketIOClient> list = roomClients.get(rid);
            if (list != null) {
                list.remove(client);
            }
            return null;
        }).when(client).leaveRoom(anyString());

        org.mockito.Mockito.doAnswer(inv -> {
            String event = inv.getArgument(0);
            Object payload = inv.getArgument(1);
            if ("state_update".equals(event) && payload instanceof StateMessage sm) {
                if (stateUpdates != null) {
                    stateUpdates.add(sm);
                }
                if (stateLatch != null) {
                    stateLatch.countDown();
                }
            } else if (("player_joined".equals(event) || "game_started".equals(event) || "player_reconnected".equals(event))
                    && payload instanceof RoomMessage rm && roomMessages != null) {
                roomMessages.add(rm);
            }
            return null;
        }).when(client).sendEvent(anyString(), any());

        return client;
    }

    @Test
    void humanAsXPlaysAndAiRespondsAsynchronously() throws Exception {
        List<StateMessage> states = new CopyOnWriteArrayList<>();
        List<RoomMessage> roomMsgs = new CopyOnWriteArrayList<>();
        // Expect 3 state_update events: initial (1), human move (2), AI move (3)
        CountDownLatch latch = new CountDownLatch(3);
        SocketIOClient human = mockClient(states, roomMsgs, latch);

        Room room = roomService.createAiRoom(human, AiDifficulty.EASY, "X");
        assertNotNull(room);
        assertEquals(GameMode.AI, room.getGameMode());
        assertEquals("O", room.getAiRole());
        assertEquals(RoomStatus.IN_PROGRESS, room.getStatus());
        assertEquals(1, room.getGame().getState().getHistory().size());

        // Second player must NOT be allowed to join an AI room
        SocketIOClient intruder = mockClient(null, null, null);
        assertNull(roomService.joinRoom(room.getRoomId(), intruder));

        // Human makes move (square 0, board 0)
        socketService.moveMade(room.getRoomId(), "move_made", human, 0, 0);

        assertTrue(latch.await(3, TimeUnit.SECONDS), "Timed out waiting for AI move");
        assertEquals(3, room.getGame().getState().getHistory().size());
        assertEquals(3, states.size());
        assertEquals(2, states.get(0).getState().getV());
        assertEquals(0, states.get(0).getState().getMoves().size());
        assertNull(states.get(0).getState().getHistory());
        assertEquals(2, states.get(2).getState().getMoves().size());
        assertNull(states.get(2).getState().getHistory());
        assertTrue(room.getGame().getState().getHistory().getLast().getXIsNext(),
                "Turn should return to X after AI (O) responds");
        assertTrue(roomMsgs.stream().anyMatch(m -> m.getGameMode() == GameMode.AI && m.getAiDifficulty() == AiDifficulty.EASY));
    }

    @Test
    void humanAsOTriggersImmediateAiOpeningMoveAndResetTriggersFreshOpeningMove() throws Exception {
        List<StateMessage> states = new CopyOnWriteArrayList<>();
        // Initial (1) + AI opening move (2)
        CountDownLatch openingLatch = new CountDownLatch(2);
        SocketIOClient human = mockClient(states, null, openingLatch);

        Room room = roomService.createAiRoom(human, AiDifficulty.MEDIUM, "O");
        assertNotNull(room);
        assertEquals("X", room.getAiRole());
        assertTrue(openingLatch.await(3, TimeUnit.SECONDS), "AI (X) did not make opening move");
        assertEquals(2, room.getGame().getState().getHistory().size());
        assertEquals(false, room.getGame().getState().getHistory().getLast().getXIsNext());

        // Now reset the board; AI (X) must make a fresh opening move!
        int beforeResetEvents = states.size();
        socketService.resetBoard(room.getRoomId(), "reset_board", human);

        long deadline = System.currentTimeMillis() + 3000;
        while (states.size() < beforeResetEvents + 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertTrue(states.size() >= beforeResetEvents + 2, "Expected reset state_update + AI opening state_update");
        assertEquals(2, room.getGame().getState().getHistory().size(),
                "After reset in AI-as-X room, history should contain initial state + AI opening move");
    }

    @Test
    void setAlmostWonTriggersAiToFinishGameWhenAiIsO() throws Exception {
        List<StateMessage> states = new CopyOnWriteArrayList<>();
        // initial (1) + setAlmostWon (2) + AI winning move (3)
        CountDownLatch latch = new CountDownLatch(3);
        SocketIOClient human = mockClient(states, null, latch);

        Room room = roomService.createAiRoom(human, AiDifficulty.HARD, "X");
        socketService.setAlmostWon(room.getRoomId(), human);

        assertTrue(latch.await(3, TimeUnit.SECONDS), "AI (O) did not respond after setAlmostWon");
        assertEquals(RoomStatus.ENDED, room.getStatus());
        assertEquals(GameResult.O_WIN, room.getGameResult());
    }

    @Test
    void leaveRoomCancelsPendingAiMoveWithoutMutatingClosedRoom() throws Exception {
        SocketIOClient human = mockClient(null, null, null);
        Room room = roomService.createAiRoom(human, AiDifficulty.HARD, "O");
        String roomId = room.getRoomId();

        // Immediately leave while AI is computing its opening move
        roomService.leaveRoom(human);
        Thread.sleep(800);

        assertNull(roomService.getRoom(roomId));
        assertEquals(1, room.getGame().getState().getHistory().size(),
                "Cancelled AI move must not mutate closed room");
        verify(human, atLeastOnce()).sendEvent(eq("room_closed"), any());
    }

    @Test
    void disconnectDuplicateDoesNotCloseRoomAndReconnectResumesAiTurn() throws Exception {
        SocketIOClient human1 = mockClient(null, null, null);
        Room room = roomService.createAiRoom(human1, AiDifficulty.EASY, "O");
        String roomId = room.getRoomId();
        String token = room.getPlayerOToken().toString();

        // Disconnect before AI finishes opening move (cancels pending AI task)
        roomService.handleDisconnect(human1);
        assertEquals(RoomStatus.WAITING_RECONNECT, room.getStatus());

        // Duplicate disconnect from same socket must be ignored (not close room!)
        roomService.handleDisconnect(human1);
        assertEquals(RoomStatus.WAITING_RECONNECT, room.getStatus());

        // Reconnect with a new socket -> must restore room and re-schedule AI opening move!
        List<StateMessage> reconnectedStates = new CopyOnWriteArrayList<>();
        List<RoomMessage> reconnectedMsgs = new CopyOnWriteArrayList<>();
        // reconnect sync state_update (1) + AI opening move state_update (2)
        CountDownLatch latch = new CountDownLatch(2);
        SocketIOClient human2 = mockClient(reconnectedStates, reconnectedMsgs, latch);

        Room reconnected = roomService.handleReconnect(human2, roomId, token);
        assertNotNull(reconnected);
        assertEquals(GameMode.AI, reconnected.getGameMode());
        assertEquals(AiDifficulty.EASY, reconnected.getAiDifficulty());
        assertTrue(latch.await(3, TimeUnit.SECONDS), "AI did not resume its turn after reconnect");
        assertEquals(2, reconnected.getGame().getState().getHistory().size());
        assertTrue(reconnectedMsgs.stream().anyMatch(m ->
                m.getGameMode() == GameMode.AI && m.getAiDifficulty() == AiDifficulty.EASY && "X".equals(m.getAiRole())));
    }

    @Test
    void socketServiceRejectsNullAndBlankRoomIdsWithoutThrowing() {
        SocketIOClient client = mockClient(null, null, null);
        socketService.moveMade(null, "move_made", client, 0, 0);
        socketService.moveMade("   ", "move_made", client, 0, 0);
        socketService.resetBoard(null, "reset_board", client);
        socketService.setAlmostWon("", client);
        verify(client, org.mockito.Mockito.times(4)).sendEvent(eq("error"), any());
    }

    @Test
    void aiMoveRollsBackInMemoryStateWhenPersistenceFails() throws Exception {
        CountDownLatch saveAttempted = new CountDownLatch(1);
        when(persistenceService.saveRoom(any(Room.class))).thenAnswer(inv -> {
            saveAttempted.countDown();
            throw new RuntimeException("Simulated DB failure");
        });

        List<StateMessage> states = new CopyOnWriteArrayList<>();
        SocketIOClient human = mockClient(states, null, null);

        Room room = roomService.createAiRoom(human, AiDifficulty.EASY, "O");
        assertTrue(saveAttempted.await(3, TimeUnit.SECONDS), "AI move did not attempt persistence");
        // Give rollback a brief moment to complete
        Thread.sleep(100);

        assertEquals(1, room.getGame().getState().getHistory().size(),
                "In-memory history must be rolled back when saveRoom fails");
        assertEquals(RoomStatus.IN_PROGRESS, room.getStatus());
        assertNull(room.getGameResult());
        assertEquals(1, states.size(), "Must not broadcast state_update when saveRoom fails");
    }
}
