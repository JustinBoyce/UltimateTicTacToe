package com.uttt.utttapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.corundumstudio.socketio.BroadcastOperations;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.messages.serverMessages.StateMessage;
import com.uttt.utttapi.persistence.RoomEntity;
import com.uttt.utttapi.persistence.RoomMapper;
import com.uttt.utttapi.persistence.RoomPersistenceService;
import com.uttt.utttapi.persistence.RoomRepository;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.RecordStatus;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.room.RoomStatus;

class RoomServiceConcurrencyTest {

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
                .thenAnswer(inv -> String.format("RM%04d", roomCodeSeq.getAndIncrement()));
        when(roomIdGenerator.generateUniqueActiveRoomId())
                .thenAnswer(inv -> String.format("RM%04d", roomCodeSeq.getAndIncrement()));

        when(server.getRoomOperations(anyString())).thenAnswer(inv -> {
            String roomId = inv.getArgument(0);
            BroadcastOperations ops = mock(BroadcastOperations.class);
            when(ops.getClients()).thenAnswer(cInv ->
                    List.copyOf(roomClients.getOrDefault(roomId, List.of())));
            return ops;
        });

        when(persistenceService.insertNewRoom(anyString(), any()))
                .thenAnswer(inv -> {
                    RoomEntity entity = roomMapper.toNewEntity(inv.getArgument(0), inv.getArgument(1));
                    entity.setId(idSeq.getAndIncrement());
                    dbStore.put(entity.getId(), entity);
                    return entity;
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
                    .filter(e -> rid.equals(e.getRoomId()) && e.getRecordStatus() == RecordStatus.ACTIVE)
                    .findFirst()
                    .map(roomMapper::toRoom);
        });

        doAnswer(inv -> {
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
    void concurrentJoinRoomAllowsOnlyOnePlayer2() throws Exception {
        SocketIOClient creator = mockClient();
        Room room = roomService.createRoomAndJoinCreator(creator);
        String roomId = room.getRoomId();

        SocketIOClient joiner1 = mockClient();
        SocketIOClient joiner2 = mockClient();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            Future<Room> f1 = pool.submit(() -> {
                ready.countDown();
                start.await();
                return roomService.joinRoom(roomId, joiner1);
            });
            Future<Room> f2 = pool.submit(() -> {
                ready.countDown();
                start.await();
                return roomService.joinRoom(roomId, joiner2);
            });

            assertTrue(ready.await(3, TimeUnit.SECONDS));
            start.countDown();

            Room r1 = f1.get(5, TimeUnit.SECONDS);
            Room r2 = f2.get(5, TimeUnit.SECONDS);

            int successes = (r1 != null ? 1 : 0) + (r2 != null ? 1 : 0);
            assertEquals(1, successes, "Exactly one concurrent joiner must succeed");

            SocketIOClient winner = r1 != null ? joiner1 : joiner2;
            SocketIOClient loser = r1 != null ? joiner2 : joiner1;
            assertEquals(winner.getSessionId(), room.getPlayer2().getSessionId());
            assertTrue(roomService.isSessionInRoom(roomId, winner.getSessionId()));
            assertFalse(roomService.isSessionInRoom(roomId, loser.getSessionId()));
            verify(creator, times(1)).sendEvent(eq("game_started"), any());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentRoomCreationBySameSessionAllowsOnlyOneRoom() throws Exception {
        SocketIOClient client = mockClient();
        CountDownLatch insertEntered = new CountDownLatch(1);
        CountDownLatch releaseInsert = new CountDownLatch(1);

        doAnswer(inv -> {
            insertEntered.countDown();
            releaseInsert.await(5, TimeUnit.SECONDS);
            RoomEntity entity = roomMapper.toNewEntity(inv.getArgument(0), inv.getArgument(1));
            entity.setId(idSeq.getAndIncrement());
            dbStore.put(entity.getId(), entity);
            return entity;
        }).when(persistenceService).insertNewRoom(anyString(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Room> first = pool.submit(() -> roomService.createRoomAndJoinCreator(client));
            assertTrue(insertEntered.await(3, TimeUnit.SECONDS));

            // While the first creation is still in DB insert, a second creation must be rejected immediately
            Room second = roomService.createAiRoom(client, AiDifficulty.EASY, "X");
            assertNull(second, "Same session must not create a second room concurrently");

            releaseInsert.countDown();
            Room created = first.get(5, TimeUnit.SECONDS);
            assertNotNull(created);
            assertTrue(roomService.isSessionInRoom(created.getRoomId(), client.getSessionId()));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void disconnectDuringRoomCreationSoftClosesOrphanRoom() throws Exception {
        SocketIOClient client = mockClient();
        CountDownLatch insertEntered = new CountDownLatch(1);
        CountDownLatch releaseInsert = new CountDownLatch(1);

        doAnswer(inv -> {
            insertEntered.countDown();
            releaseInsert.await(5, TimeUnit.SECONDS);
            RoomEntity entity = roomMapper.toNewEntity(inv.getArgument(0), inv.getArgument(1));
            entity.setId(idSeq.getAndIncrement());
            dbStore.put(entity.getId(), entity);
            return entity;
        }).when(persistenceService).insertNewRoom(anyString(), any());

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Room> creation = pool.submit(() -> roomService.createRoomAndJoinCreator(client));
            assertTrue(insertEntered.await(3, TimeUnit.SECONDS));

            roomService.handleDisconnect(client);
            releaseInsert.countDown();

            Room result = creation.get(5, TimeUnit.SECONDS);
            assertNull(result, "Creation should abort and return null after mid-creation disconnect");
            verify(persistenceService, times(1)).softClose(any(Room.class), eq(GameResult.CANCELLED));
            assertEquals(1, dbStore.size());
            RoomEntity saved = dbStore.values().iterator().next();
            assertEquals(RecordStatus.INACTIVE, saved.getRecordStatus());
            assertNull(roomService.getRoom(saved.getRoomId()));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void roomLockAndMoveMadeNormalizeRoomIdCasing() {
        SocketIOClient p1 = mockClient();
        SocketIOClient p2 = mockClient();
        Room room = roomService.createRoomAndJoinCreator(p1);
        String upper = room.getRoomId();
        String lower = "  " + upper.toLowerCase() + " ";

        assertSame(roomService.getRoomLock(upper), roomService.getRoomLock(lower));

        assertNotNull(roomService.joinRoom(lower, p2));
        List<StateMessage> p1States = new ArrayList<>();
        doAnswer(inv -> {
            if ("state_update".equals(inv.getArgument(0)) && inv.getArgument(1) instanceof StateMessage sm) {
                p1States.add(sm);
            }
            return null;
        }).when(p1).sendEvent(anyString(), any());

        socketService.moveMade(lower, "move_made", p1, 0, 0);

        assertEquals(2, room.getGame().getState().getHistory().size());
        assertEquals(1, p1States.size());
        assertEquals(2, p1States.get(0).getState().getV());
        assertEquals(1, p1States.get(0).getState().getMoves().size());
        assertNull(p1States.get(0).getState().getHistory());
        verify(p1, times(2)).sendEvent(eq("state_update"), any(StateMessage.class));
        verify(p2, times(2)).sendEvent(eq("state_update"), any(StateMessage.class));
    }

    @Test
    void sweepDoesNotEvictReusedRoomCodeWithNewDbId() {
        SocketIOClient p1 = mockClient();
        Room newRoom = roomService.createRoomAndJoinCreator(p1);
        String roomId = newRoom.getRoomId();
        Long oldDbId = newRoom.getDbId() - 10;

        RoomRepository.ExpiredRoomRef staleRef = new RoomRepository.ExpiredRoomRef() {
            @Override
            public Long getId() {
                return oldDbId;
            }

            @Override
            public String getRoomId() {
                return roomId;
            }
        };

        when(persistenceService.findExpiredReconnectRefs(any(Instant.class)))
                .thenReturn(List.of(staleRef));
        when(persistenceService.softCloseIfStillExpiredReconnect(eq(oldDbId), any(Instant.class)))
                .thenReturn(true);

        roomService.sweepExpiredReconnectsFromDb();

        assertSame(newRoom, roomService.getRoom(roomId), "Sweep for old dbId must not evict reused active room");
        assertTrue(roomService.isSessionInRoom(roomId, p1.getSessionId()));
    }

    @Test
    void sweepSkipsEvictionWhenRoomReconnectedBeforeSoftClose() {
        SocketIOClient p1 = mockClient();
        Room room = roomService.createRoomAndJoinCreator(p1);
        String roomId = room.getRoomId();
        Long dbId = room.getDbId();

        RoomRepository.ExpiredRoomRef ref = new RoomRepository.ExpiredRoomRef() {
            @Override
            public Long getId() {
                return dbId;
            }

            @Override
            public String getRoomId() {
                return roomId;
            }
        };

        when(persistenceService.findExpiredReconnectRefs(any(Instant.class)))
                .thenReturn(List.of(ref));
        when(persistenceService.softCloseIfStillExpiredReconnect(eq(dbId), any(Instant.class)))
                .thenReturn(false);

        roomService.sweepExpiredReconnectsFromDb();

        assertSame(room, roomService.getRoom(roomId), "Sweep must not evict room if conditional soft-close returned false");
    }

    @Test
    void moveMadeRollsBackInMemoryStateWhenPersistenceFails() {
        SocketIOClient p1 = mockClient();
        SocketIOClient p2 = mockClient();
        Room room = roomService.createRoomAndJoinCreator(p1);
        assertNotNull(roomService.joinRoom(room.getRoomId(), p2));

        AtomicInteger saveCalls = new AtomicInteger(0);
        when(persistenceService.saveRoom(any(Room.class))).thenAnswer(inv -> {
            saveCalls.incrementAndGet();
            throw new RuntimeException("Simulated DB failure");
        });

        List<StateMessage> p1States = new ArrayList<>();
        doAnswer(inv -> {
            if ("state_update".equals(inv.getArgument(0)) && inv.getArgument(1) instanceof StateMessage sm) {
                p1States.add(sm);
            }
            return null;
        }).when(p1).sendEvent(anyString(), any());

        socketService.moveMade(room.getRoomId(), "move_made", p1, 0, 0);

        assertEquals(1, saveCalls.get());
        assertEquals(1, room.getGame().getState().getHistory().size(),
                "In-memory history must roll back when saveRoom fails");
        assertEquals(RoomStatus.IN_PROGRESS, room.getStatus());
        assertNull(room.getGameResult());
        assertTrue(p1States.isEmpty(), "Must not broadcast state_update when saveRoom fails");
        verify(p1).sendEvent(eq("error"), any());
    }

    @Test
    void createRoomRetriesOnActiveRoomIdUniqueConstraintViolation() {
        SocketIOClient client = mockClient();
        AtomicInteger attempts = new AtomicInteger(0);
        when(persistenceService.insertNewRoom(anyString(), any())).thenAnswer(inv -> {
            if (attempts.incrementAndGet() == 1) {
                throw new org.springframework.dao.DataIntegrityViolationException(
                        "duplicate key value violates unique constraint \"uq_rooms_active_room_id\"");
            }
            RoomEntity entity = roomMapper.toNewEntity(inv.getArgument(0), inv.getArgument(1));
            entity.setId(idSeq.getAndIncrement());
            dbStore.put(entity.getId(), entity);
            return entity;
        });

        Room created = roomService.createRoomAndJoinCreator(client);

        assertNotNull(created);
        assertEquals(2, attempts.get());
        assertTrue(roomService.isSessionInRoom(created.getRoomId(), client.getSessionId()));
    }
}
