package com.uttt.utttapi.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserSessionRepository extends JpaRepository<UserSessionEntity, UUID> {

    Optional<UserSessionEntity> findByTokenHash(String tokenHash);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE UserSessionEntity s
            SET s.revokedAt = :revokedAt
            WHERE s.id = :sessionId AND s.revokedAt IS NULL
            """)
    int revokeSession(@Param("sessionId") UUID sessionId, @Param("revokedAt") Instant revokedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM UserSessionEntity s
            WHERE s.expiresAt < :cutoff
               OR (s.revokedAt IS NOT NULL AND s.revokedAt < :cutoff)
            """)
    int deleteExpiredOrRevokedBefore(@Param("cutoff") Instant cutoff);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE user_sessions
            SET revoked_at = :revokedAt
            WHERE id IN (
                SELECT id
                FROM user_sessions
                WHERE user_id = :userId
                  AND id <> :keepSessionId
                  AND revoked_at IS NULL
                  AND expires_at > :now
                ORDER BY last_used_at DESC, created_at DESC, id DESC
                OFFSET :keepOthersCount
            )
            """, nativeQuery = true)
    int revokeExcessActiveSessions(
            @Param("userId") UUID userId,
            @Param("keepSessionId") UUID keepSessionId,
            @Param("now") Instant now,
            @Param("revokedAt") Instant revokedAt,
            @Param("keepOthersCount") int keepOthersCount);
}
