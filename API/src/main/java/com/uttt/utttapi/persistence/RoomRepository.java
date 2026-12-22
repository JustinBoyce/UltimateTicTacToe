package com.uttt.utttapi.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.RecordStatus;
import com.uttt.utttapi.room.RoomStatus;

public interface RoomRepository extends JpaRepository<RoomEntity, Long> {

    Optional<RoomEntity> findByRoomIdAndRecordStatus(String roomId, RecordStatus recordStatus);

    boolean existsByRoomIdAndRecordStatus(String roomId, RecordStatus recordStatus);

    interface ExpiredRoomRef {
        Long getId();
        String getRoomId();
    }

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RoomEntity r
            SET r.gameStatus = :gameStatus,
                r.gameResult = :gameResult,
                r.gameMode = :gameMode,
                r.aiDifficulty = :aiDifficulty,
                r.aiRole = :aiRole,
                r.gameState = :gameState,
                r.playerXToken = :playerXToken,
                r.playerOToken = :playerOToken,
                r.playerXUserId = :playerXUserId,
                r.playerOUserId = :playerOUserId,
                r.roundNumber = :roundNumber,
                r.debugModified = :debugModified,
                r.disconnectedPlayerToken = :disconnectedPlayerToken,
                r.disconnectAt = :disconnectAt,
                r.lastActivity = :lastActivity,
                r.version = r.version + 1
            WHERE r.id = :id AND r.version = :expectedVersion
            """)
    int updateRoomIfVersionMatches(
            @Param("id") Long id,
            @Param("expectedVersion") Long expectedVersion,
            @Param("gameStatus") RoomStatus gameStatus,
            @Param("gameResult") GameResult gameResult,
            @Param("gameMode") GameMode gameMode,
            @Param("aiDifficulty") AiDifficulty aiDifficulty,
            @Param("aiRole") String aiRole,
            @Param("gameState") PersistedGameState gameState,
            @Param("playerXToken") UUID playerXToken,
            @Param("playerOToken") UUID playerOToken,
            @Param("playerXUserId") UUID playerXUserId,
            @Param("playerOUserId") UUID playerOUserId,
            @Param("roundNumber") Integer roundNumber,
            @Param("debugModified") boolean debugModified,
            @Param("disconnectedPlayerToken") UUID disconnectedPlayerToken,
            @Param("disconnectAt") Instant disconnectAt,
            @Param("lastActivity") Instant lastActivity);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM RoomEntity r
            WHERE r.recordStatus = com.uttt.utttapi.room.RecordStatus.INACTIVE
              AND r.closedAt IS NOT NULL
              AND r.closedAt < :cutoff
            """)
    int deleteInactiveClosedBefore(@Param("cutoff") Instant cutoff);

    @Query("""
            SELECT r.id AS id, r.roomId AS roomId
            FROM RoomEntity r
            WHERE r.recordStatus = com.uttt.utttapi.room.RecordStatus.ACTIVE
              AND r.gameStatus = com.uttt.utttapi.room.RoomStatus.WAITING_RECONNECT
              AND r.disconnectAt IS NOT NULL
              AND r.disconnectAt < :cutoff
            """)
    List<ExpiredRoomRef> findExpiredReconnectRefs(@Param("cutoff") Instant cutoff);

    @Query("""
            SELECT r FROM RoomEntity r
            WHERE r.recordStatus = com.uttt.utttapi.room.RecordStatus.ACTIVE
              AND r.gameStatus = com.uttt.utttapi.room.RoomStatus.WAITING_RECONNECT
              AND r.disconnectAt IS NOT NULL
              AND r.disconnectAt < :cutoff
            """)
    List<RoomEntity> findActiveWaitingReconnectExpired(@Param("cutoff") Instant cutoff);
}
