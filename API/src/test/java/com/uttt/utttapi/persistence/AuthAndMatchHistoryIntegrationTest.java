package com.uttt.utttapi.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import com.uttt.utttapi.auth.AuthService;
import com.uttt.utttapi.auth.AuthUserDto;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.match.AccountSummaryDto;
import com.uttt.utttapi.match.MatchHistoryService;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.support.PostgresIntegrationTestBase;

@SpringBootTest
@TestPropertySource(properties = {
        "uttt.auth.dev-login-enabled=true",
        "uttt.stats.include-debug-matches=false"
})
@EnabledIf("com.uttt.utttapi.support.DockerTestSupport#enabled")
class AuthAndMatchHistoryIntegrationTest extends PostgresIntegrationTestBase {

    @Autowired
    private AuthService authService;

    @Autowired
    private MatchHistoryService matchHistoryService;

    @Autowired
    private RoomPersistenceService roomPersistenceService;

    @Autowired
    private RoomMapper roomMapper;

    @Autowired
    private RoomIdGenerator roomIdGenerator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywayV4CreatesTablesIndexesAndRls() {
        for (String table : new String[] { "users", "user_identities", "user_sessions", "matches" }) {
            Boolean rls = jdbcTemplate.queryForObject(
                    "SELECT rowsecurity FROM pg_tables WHERE schemaname = 'public' AND tablename = ?",
                    Boolean.class,
                    table);
            assertEquals(Boolean.TRUE, rls, "Expected RLS enabled on table " + table);
        }

        Integer uniqueMatchIdx = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'matches'
                  AND indexname = 'uq_matches_room_round'
                """,
                Integer.class);
        assertEquals(1, uniqueMatchIdx);
    }

    @Test
    void fullAuthSessionLifecycleAndProfileUpdate() {
        String sub = "google-sub-" + UUID.randomUUID();
        AuthService.SignInResult first = authService.signInDev(
                sub, "Alice One", "alice@example.com", "https://lh3.googleusercontent.com/alice1");
        assertNotNull(first.rawSessionToken());
        assertEquals("Alice One", first.user().getDisplayName());

        AuthService.ValidatedSession validated = authService.validateSessionToken(first.rawSessionToken()).orElseThrow();
        assertEquals(first.user().getId(), validated.user().getId());

        UUID userId = UUID.fromString(first.user().getId());
        AuthUserDto renamed = authService.updateDisplayName(userId, "Captain Alice");
        assertEquals("Captain Alice", renamed.getDisplayName());

        // Subsequent sign-in with same Google sub must preserve custom display name while updating avatar
        AuthService.SignInResult second = authService.signInDev(
                sub, "Alice Google Name", "alice@example.com", "https://lh3.googleusercontent.com/alice2");
        assertEquals(first.user().getId(), second.user().getId());
        assertEquals("Captain Alice", second.user().getDisplayName());
        assertEquals("https://lh3.googleusercontent.com/alice2", second.user().getAvatarUrl());

        // Revoking first session invalidates only that session
        authService.revokeSession(first.authSessionId());
        assertTrue(authService.validateSessionToken(first.rawSessionToken()).isEmpty());
        assertTrue(authService.validateSessionToken(second.rawSessionToken()).isPresent());

        // Backdate revoked session and verify purge cleans it up
        jdbcTemplate.update(
                "UPDATE user_sessions SET revoked_at = now() - interval '3 days' WHERE id = ?",
                first.authSessionId());
        int purged = authService.purgeExpiredAndRevokedSessions();
        assertTrue(purged >= 1);

        // Enforce active session cap (default 10): create 12 sessions and verify oldest 2 are revoked
        String capSub = "google-cap-sub-" + UUID.randomUUID();
        java.util.List<AuthService.SignInResult> sessions = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            sessions.add(authService.signInDev(capSub, "CapUser", "cap@example.com", null));
        }
        assertTrue(authService.validateSessionToken(sessions.get(0).rawSessionToken()).isEmpty(),
                "Oldest session beyond cap should be revoked");
        assertTrue(authService.validateSessionToken(sessions.get(1).rawSessionToken()).isEmpty(),
                "Second oldest session beyond cap should be revoked");
        assertTrue(authService.validateSessionToken(sessions.get(2).rawSessionToken()).isPresent(),
                "Newest 10 sessions should remain active");
        assertTrue(authService.validateSessionToken(sessions.get(11).rawSessionToken()).isPresent(),
                "Most recent session should remain active");

        // Absolute session max lifetime cap (default 30 days): even with future expires_at, created_at > 30d ago fails
        AuthService.SignInResult latest = sessions.get(11);
        jdbcTemplate.update(
                "UPDATE user_sessions SET created_at = now() - interval '31 days', expires_at = now() + interval '5 days' WHERE id = ?",
                latest.authSessionId());
        assertTrue(authService.validateSessionToken(latest.rawSessionToken()).isEmpty(),
                "Session past absolute max lifetime must be rejected");
    }

    @Test
    void matchHistoryRecordsRematchesAggregatesStatsExcludesDebugAndSurvivesRoomPurge() {
        AuthService.SignInResult aliceSignIn = authService.signInDev(
                "sub-alice-" + UUID.randomUUID(), "Alice", "alice2@example.com", "https://lh3.googleusercontent.com/a");
        AuthService.SignInResult bobSignIn = authService.signInDev(
                "sub-bob-" + UUID.randomUUID(), "Bob", "bob2@example.com", "https://lh3.googleusercontent.com/b");
        UUID aliceId = UUID.fromString(aliceSignIn.user().getId());
        UUID bobId = UUID.fromString(bobSignIn.user().getId());

        // 1. PvP room: Round 1 Alice (X) wins, Round 2 Draw, Round 3 debug-modified O_WIN (excluded from W/L stats)
        String pvpCode = roomIdGenerator.generateUniqueActiveRoomId();
        RoomEntity pvpEntity = roomPersistenceService.insertNewRoom(pvpCode, UUID.randomUUID(), aliceId);
        Room pvpRoom = roomMapper.toRoom(pvpEntity);
        pvpRoom.setPlayerXDisplayName("Alice");
        pvpRoom.setPlayerOUserId(bobId);
        pvpRoom.setPlayerODisplayName("Bob");
        pvpRoom.getGame().makeMove(0, 4);
        pvpRoom.getGame().makeMove(4, 0);
        roomPersistenceService.saveRoom(pvpRoom);

        assertTrue(matchHistoryService.recordCompletedRound(pvpRoom, GameResult.X_WIN));
        // Duplicate call for same (roomDbId, roundNumber=1) must be ignored idempotently
        assertFalse(matchHistoryService.recordCompletedRound(pvpRoom, GameResult.X_WIN));

        // Round 2 rematch -> DRAW
        pvpRoom.setRoundNumber(2);
        pvpRoom.setDebugModified(false);
        assertTrue(matchHistoryService.recordCompletedRound(pvpRoom, GameResult.DRAW));

        // Round 3 debug-modified -> O_WIN (should appear in history flagged as debug, but excluded from official W/L)
        pvpRoom.setRoundNumber(3);
        pvpRoom.setDebugModified(true);
        assertTrue(matchHistoryService.recordCompletedRound(pvpRoom, GameResult.O_WIN));

        // 2. AI room: Alice (O) vs Hard AI (X) -> AI wins (Alice loss)
        String aiCode = roomIdGenerator.generateUniqueActiveRoomId();
        RoomEntity aiEntity = roomPersistenceService.insertNewAiRoom(
                aiCode, UUID.randomUUID(), aliceId, "O", AiDifficulty.HARD, "X");
        Room aiRoom = roomMapper.toRoom(aiEntity);
        aiRoom.setPlayerODisplayName("Alice");
        assertTrue(matchHistoryService.recordCompletedRound(aiRoom, GameResult.X_WIN));

        // 3. Soft-close & purge PvP room -> matches must remain intact with room_db_id SET NULL!
        roomPersistenceService.softClose(pvpRoom, GameResult.X_WIN);
        jdbcTemplate.update(
                "UPDATE rooms SET closed_at = now() - interval '45 days' WHERE id = ?",
                pvpEntity.getId());
        int purgedRooms = roomPersistenceService.purgeInactiveRoomsClosedBefore(Instant.now().minusSeconds(30L * 86400));
        assertTrue(purgedRooms >= 1);

        // Verify Alice's stats & history
        AccountSummaryDto aliceSummary = matchHistoryService.getAccountSummary(aliceId, 2, 0);
        assertEquals(2, aliceSummary.getStats().getPvp().getPlayed()); // Round 1 W + Round 2 D (Round 3 debug excluded)
        assertEquals(1, aliceSummary.getStats().getPvp().getWins());
        assertEquals(0, aliceSummary.getStats().getPvp().getLosses());
        assertEquals(1, aliceSummary.getStats().getPvp().getDraws());

        assertEquals(1, aliceSummary.getStats().getAi().getPlayed());
        assertEquals(0, aliceSummary.getStats().getAi().getWins());
        assertEquals(1, aliceSummary.getStats().getAi().getLosses());

        assertEquals(3, aliceSummary.getStats().getOverall().getPlayed());
        assertEquals(1, aliceSummary.getStats().getOverall().getWins());
        assertEquals(1, aliceSummary.getStats().getOverall().getLosses());
        assertEquals(1, aliceSummary.getStats().getOverall().getDraws());

        // Pagination check (4 total matches in history, page size 2 -> hasMore = true)
        assertEquals(2, aliceSummary.getRecentMatches().size());
        assertTrue(aliceSummary.isHasMore());
        assertEquals("Computer (Hard)", aliceSummary.getRecentMatches().get(0).getOpponentName());
        assertEquals("LOSS", aliceSummary.getRecentMatches().get(0).getOutcome());
        assertNull(aliceSummary.getRecentMatches().get(0).getOpponentAvatarUrl());

        AccountSummaryDto page2 = matchHistoryService.getAccountSummary(aliceId, 2, 2);
        assertEquals(2, page2.getRecentMatches().size());
        assertFalse(page2.isHasMore());
        assertEquals("Bob", page2.getRecentMatches().get(1).getOpponentName());
        assertEquals("https://lh3.googleusercontent.com/b", page2.getRecentMatches().get(1).getOpponentAvatarUrl());
        assertEquals("WIN", page2.getRecentMatches().get(1).getOutcome());

        // Verify Bob's stats (0 W, 1 L, 1 D in PvP)
        AccountSummaryDto bobSummary = matchHistoryService.getAccountSummary(bobId, 10, 0);
        assertEquals(2, bobSummary.getStats().getOverall().getPlayed());
        assertEquals(0, bobSummary.getStats().getOverall().getWins());
        assertEquals(1, bobSummary.getStats().getOverall().getLosses());
        assertEquals(1, bobSummary.getStats().getOverall().getDraws());
    }
}
