package com.uttt.utttapi.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.RecordStatus;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.room.RoomStatus;
import com.uttt.utttapi.support.PostgresIntegrationTestBase;

@SpringBootTest
@EnabledIf("com.uttt.utttapi.support.DockerTestSupport#enabled")
class RoomPersistenceIntegrationTest extends PostgresIntegrationTestBase {

    @Autowired
    private RoomPersistenceService roomPersistenceService;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private RoomMapper roomMapper;

    @Autowired
    private RoomIdGenerator roomIdGenerator;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void insertAndLoadActiveRoom() {
        String roomId = roomIdGenerator.generateUniqueActiveRoomId();
        UUID xToken = UUID.randomUUID();
        RoomEntity entity = roomPersistenceService.insertNewRoom(roomId, xToken);
        assertNotNull(entity.getId());

        Room loaded = roomPersistenceService.findActiveByRoomId(roomId).orElseThrow();
        assertEquals(roomId, loaded.getRoomId());
        assertEquals(xToken, loaded.getPlayerXToken());
        assertEquals(RoomStatus.WAITING_FOR_PLAYER, loaded.getStatus());
    }

    @Test
    void softCloseAndReuseRoomCode() {
        String roomId = "ABC123";
        RoomEntity first = roomPersistenceService.insertNewRoom(roomId, UUID.randomUUID());
        Room room = roomMapper.toRoom(first);
        roomPersistenceService.softClose(room, GameResult.CANCELLED);

        assertTrue(roomPersistenceService.findActiveByRoomId(roomId).isEmpty());
        RoomEntity inactive = roomRepository.findById(first.getId()).orElseThrow();
        assertEquals(RecordStatus.INACTIVE, inactive.getRecordStatus());
        assertEquals(GameResult.CANCELLED, inactive.getGameResult());

        RoomEntity second = roomPersistenceService.insertNewRoom(roomId, UUID.randomUUID());
        assertTrue(second.getId() > first.getId());
        assertEquals(RecordStatus.ACTIVE, second.getRecordStatus());
    }

    @Test
    void insertAndLoadActiveAiRoom() {
        String roomId = roomIdGenerator.generateUniqueActiveRoomId();
        UUID humanToken = UUID.randomUUID();
        RoomEntity entity = roomPersistenceService.insertNewAiRoom(
                roomId, humanToken, "X", AiDifficulty.HARD, "O");
        assertNotNull(entity.getId());

        Room loaded = roomPersistenceService.findActiveByRoomId(roomId).orElseThrow();
        assertEquals(GameMode.AI, loaded.getGameMode());
        assertEquals(AiDifficulty.HARD, loaded.getAiDifficulty());
        assertEquals("O", loaded.getAiRole());
        assertEquals(RoomStatus.IN_PROGRESS, loaded.getStatus());

        // Soft close preserves AI metadata for analytics
        roomPersistenceService.softClose(loaded, GameResult.X_WIN);
        RoomEntity closed = roomRepository.findById(entity.getId()).orElseThrow();
        assertEquals(RecordStatus.INACTIVE, closed.getRecordStatus());
        assertEquals(GameResult.X_WIN, closed.getGameResult());
        assertEquals(GameMode.AI, closed.getGameMode());
        assertEquals(AiDifficulty.HARD, closed.getAiDifficulty());
        assertEquals("O", closed.getAiRole());
    }

    @Test
    void rejectsInconsistentPvpWithAiFieldsViaCheckConstraint() {
        RoomEntity bad = roomMapper.toNewEntity("BAD123", UUID.randomUUID());
        bad.setAiDifficulty(AiDifficulty.EASY);
        assertThrows(DataIntegrityViolationException.class, () -> roomRepository.saveAndFlush(bad));
    }

    @Test
    void roomIdGeneratorProducesSixCharCode() {
        String id = roomIdGenerator.generateUniqueActiveRoomId();
        assertEquals(6, id.length());
        assertTrue(RoomIdGenerator.isValidRoomId(id));
    }

    @Test
    void softCloseIfStillExpiredReconnectChecksCurrentState() {
        String roomId = roomIdGenerator.generateUniqueActiveRoomId();
        RoomEntity entity = roomPersistenceService.insertNewRoom(roomId, UUID.randomUUID());
        Room room = roomMapper.toRoom(entity);
        room.setStatus(RoomStatus.WAITING_RECONNECT);
        room.setDisconnectTime(Instant.now().minusSeconds(120));
        roomPersistenceService.saveRoom(room);

        Instant cutoff = Instant.now().minusSeconds(60);
        List<RoomRepository.ExpiredRoomRef> refs = roomPersistenceService.findExpiredReconnectRefs(cutoff);
        assertTrue(refs.stream().anyMatch(r -> entity.getId().equals(r.getId()) && roomId.equals(r.getRoomId())));

        assertTrue(roomPersistenceService.softCloseIfStillExpiredReconnect(entity.getId(), cutoff));
        assertFalse(roomPersistenceService.softCloseIfStillExpiredReconnect(entity.getId(), cutoff));

        RoomEntity closed = roomRepository.findById(entity.getId()).orElseThrow();
        assertEquals(RecordStatus.INACTIVE, closed.getRecordStatus());
        assertEquals(GameResult.RECONNECT_TIMEOUT, closed.getGameResult());
    }

    @Test
    void saveRoomRetriesInFreshTransactionOnOptimisticLockFailure() {
        String roomId = roomIdGenerator.generateUniqueActiveRoomId();
        RoomEntity entity = roomPersistenceService.insertNewRoom(roomId, UUID.randomUUID());
        Room room = roomMapper.toRoom(entity);
        room.setStatus(RoomStatus.IN_PROGRESS);

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        RoomEntity loaded = roomRepository.findById(entity.getId()).orElseThrow();
        // Bump version in a separate transaction to confirm optimistic locking is active
        txTemplate.executeWithoutResult(status -> {
            RoomEntity other = roomRepository.findById(entity.getId()).orElseThrow();
            other.setGameStatus(RoomStatus.WAITING_RECONNECT);
            roomRepository.saveAndFlush(other);
        });

        loaded.setGameStatus(RoomStatus.IN_PROGRESS);
        assertThrows(ObjectOptimisticLockingFailureException.class, () -> roomRepository.saveAndFlush(loaded));

        // saveRoom reads fresh row inside REQUIRES_NEW and succeeds
        Room saved = roomPersistenceService.saveRoom(room);
        assertEquals(RoomStatus.IN_PROGRESS, saved.getStatus());
        assertEquals(2L, saved.getVersion());
    }

    @Test
    void directSaveRoomPersistsCompactJsonbAndBumpsVersion() {
        String roomId = roomIdGenerator.generateCandidate();
        RoomEntity entity = roomPersistenceService.insertNewRoom(roomId, UUID.randomUUID());
        Room room = roomMapper.toRoom(entity);
        assertEquals(0L, room.getVersion());

        room.setStatus(RoomStatus.IN_PROGRESS);
        room.getGame().makeMove(0, 4);
        room.getGame().makeMove(4, 0);

        Room saved = roomPersistenceService.saveRoom(room);
        assertEquals(1L, saved.getVersion());

        String rawJson = jdbcTemplate.queryForObject(
                "SELECT game_state::text FROM rooms WHERE id = ?", String.class, entity.getId());
        assertNotNull(rawJson);
        assertTrue(rawJson.contains("\"v\": 2") || rawJson.contains("\"v\":2"),
                "Expected compact v2 JSONB, got: " + rawJson);
        assertFalse(rawJson.contains("\"history\""),
                "Compact v2 JSONB must not store full history snapshots: " + rawJson);

        Room reloaded = roomPersistenceService.findActiveByRoomId(roomId).orElseThrow();
        assertEquals(1L, reloaded.getVersion());
        assertEquals(room.getGame().getState(), reloaded.getGame().getState());
    }

    @Test
    void loadsLegacyV1HistoryJsonbRowWithoutError() throws Exception {
        String roomId = "LEG001";
        UltimateTicTacToe game = new UltimateTicTacToe();
        game.makeMove(0, 4);
        game.makeMove(4, 0);
        String legacyJson = objectMapper.writeValueAsString(game.getState());

        jdbcTemplate.update(
                """
                INSERT INTO rooms (room_id, record_status, game_status, game_mode, game_state, version)
                VALUES (?, 'ACTIVE', 'IN_PROGRESS', 'PVP', CAST(? AS jsonb), 0)
                """,
                roomId, legacyJson);

        Room loaded = roomPersistenceService.findActiveByRoomId(roomId).orElseThrow();
        assertEquals(3, loaded.getGame().getState().getHistory().size());
        assertEquals(game.getState(), loaded.getGame().getState());
    }

    @Test
    void purgeInactiveRoomsClosedBeforeRemovesOnlyOldInactiveRows() {
        RoomEntity oldInactive = roomPersistenceService.insertNewRoom("OLD001", UUID.randomUUID());
        RoomEntity recentInactive = roomPersistenceService.insertNewRoom("NEW001", UUID.randomUUID());
        RoomEntity active = roomPersistenceService.insertNewRoom("ACT001", UUID.randomUUID());

        roomPersistenceService.softClose(roomMapper.toRoom(oldInactive), GameResult.CANCELLED);
        roomPersistenceService.softClose(roomMapper.toRoom(recentInactive), GameResult.CANCELLED);
        jdbcTemplate.update(
                "UPDATE rooms SET closed_at = now() - interval '45 days' WHERE id = ?",
                oldInactive.getId());

        int purged = roomPersistenceService.purgeInactiveRoomsClosedBefore(Instant.now().minusSeconds(30L * 86400));
        assertTrue(purged >= 1);
        assertTrue(roomRepository.findById(oldInactive.getId()).isEmpty());
        assertTrue(roomRepository.findById(recentInactive.getId()).isPresent());
        assertTrue(roomRepository.findById(active.getId()).isPresent());
    }

    @Test
    void flywayV3OptimizesIndexesFillfactorAndRls() {
        Integer droppedCount = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'rooms'
                  AND indexname IN ('idx_rooms_room_id', 'idx_rooms_record_status')
                """,
                Integer.class);
        assertEquals(0, droppedCount);

        Integer partialRetentionIdx = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'rooms'
                  AND indexname = 'idx_rooms_inactive_closed_at'
                """,
                Integer.class);
        assertEquals(1, partialRetentionIdx);

        Boolean rlsEnabled = jdbcTemplate.queryForObject(
                "SELECT rowsecurity FROM pg_tables WHERE schemaname = 'public' AND tablename = 'rooms'",
                Boolean.class);
        assertEquals(Boolean.TRUE, rlsEnabled);

        String relOptions = jdbcTemplate.queryForObject(
                "SELECT array_to_string(reloptions, ',') FROM pg_class WHERE relname = 'rooms'",
                String.class);
        assertNotNull(relOptions);
        assertTrue(relOptions.contains("fillfactor=80"), "Expected fillfactor=80, got: " + relOptions);
    }
}
