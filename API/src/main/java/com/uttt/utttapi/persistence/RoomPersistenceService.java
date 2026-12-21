package com.uttt.utttapi.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.RecordStatus;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomStatus;

@Service
public class RoomPersistenceService {

    private static final int MAX_OPTIMISTIC_RETRIES = 3;

    private final RoomRepository roomRepository;
    private final RoomMapper roomMapper;
    private final TransactionTemplate saveRoomTxTemplate;

    public RoomPersistenceService(
            RoomRepository roomRepository,
            RoomMapper roomMapper,
            PlatformTransactionManager transactionManager) {
        this.roomRepository = roomRepository;
        this.roomMapper = roomMapper;
        this.saveRoomTxTemplate = new TransactionTemplate(transactionManager);
        this.saveRoomTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public RoomEntity insertNewRoom(String roomId, UUID playerXToken) {
        RoomEntity entity = roomMapper.toNewEntity(roomId, playerXToken);
        return roomRepository.save(entity);
    }

    @Transactional
    public RoomEntity insertNewAiRoom(
            String roomId,
            UUID humanToken,
            String humanRole,
            AiDifficulty aiDifficulty,
            String aiRole) {
        RoomEntity entity = roomMapper.toNewAiEntity(roomId, humanToken, humanRole, aiDifficulty, aiRole);
        return roomRepository.save(entity);
    }

    public Room saveRoom(Room room) {
        ObjectOptimisticLockingFailureException lastFailure = null;
        for (int attempt = 0; attempt < MAX_OPTIMISTIC_RETRIES; attempt++) {
            try {
                return saveRoomTxTemplate.execute(status -> {
                    RoomEntity entity = roomRepository.findById(room.getDbId())
                            .orElseThrow(() -> new IllegalStateException(
                                    "Room entity not found for id " + room.getDbId()));
                    roomMapper.syncToEntity(room, entity);
                    RoomEntity saved = roomRepository.saveAndFlush(entity);
                    return roomMapper.toRoom(saved);
                });
            } catch (ObjectOptimisticLockingFailureException ex) {
                lastFailure = ex;
            }
        }
        throw lastFailure;
    }

    @Transactional(readOnly = true)
    public Optional<Room> findActiveByRoomId(String roomId) {
        return roomRepository.findByRoomIdAndRecordStatus(roomId, RecordStatus.ACTIVE)
                .map(roomMapper::toRoom);
    }

    @Transactional
    public void softClose(Room room, GameResult gameResult) {
        RoomEntity entity = roomRepository.findById(room.getDbId())
                .orElseThrow(() -> new IllegalStateException("Room entity not found for id " + room.getDbId()));
        GameResult finalResult = entity.getGameResult() != null ? entity.getGameResult() : gameResult;
        roomMapper.applySoftClose(entity, finalResult);
        roomRepository.save(entity);
    }

    @Transactional(readOnly = true)
    public List<RoomRepository.ExpiredRoomRef> findExpiredReconnectRefs(Instant cutoff) {
        return roomRepository.findExpiredReconnectRefs(cutoff);
    }

    @Transactional
    public boolean softCloseIfStillExpiredReconnect(Long dbId, Instant cutoff) {
        return roomRepository.findById(dbId)
                .filter(entity -> entity.getRecordStatus() == RecordStatus.ACTIVE
                        && entity.getGameStatus() == RoomStatus.WAITING_RECONNECT
                        && entity.getDisconnectAt() != null
                        && entity.getDisconnectAt().isBefore(cutoff))
                .map(entity -> {
                    roomMapper.applySoftClose(entity, GameResult.RECONNECT_TIMEOUT);
                    roomRepository.saveAndFlush(entity);
                    return true;
                })
                .orElse(false);
    }
}
