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
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
    }
}
