package com.uttt.utttapi.match;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.uttt.utttapi.auth.AuthException;
import com.uttt.utttapi.auth.AuthService;
import com.uttt.utttapi.auth.AuthUserDto;
import com.uttt.utttapi.auth.UserEntity;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.Room;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class MatchHistoryService {

    public static final int DEFAULT_HISTORY_LIMIT = 20;
    public static final int MAX_HISTORY_LIMIT = 50;

    private static final String INSERT_MATCH_SQL = """
            INSERT INTO matches (
                room_db_id, room_code, round_number, game_mode, ai_difficulty, ai_role,
                player_x_user_id, player_o_user_id, player_x_name, player_o_name,
                result, move_count, is_debug_modified, ended_at
            ) VALUES (
                :roomDbId, :roomCode, :roundNumber, :gameMode, :aiDifficulty, :aiRole,
                :playerXUserId, :playerOUserId, :playerXName, :playerOName,
                :result, :moveCount, :debugModified, :endedAt
            )
            ON CONFLICT (room_db_id, round_number) WHERE room_db_id IS NOT NULL DO NOTHING
            """;

    private static final String STATS_SQL = """
            WITH user_matches AS (
                SELECT game_mode, result, 'X' AS my_role, is_debug_modified
                FROM matches
                WHERE player_x_user_id = :userId
                UNION ALL
                SELECT game_mode, result, 'O' AS my_role, is_debug_modified
                FROM matches
                WHERE player_o_user_id = :userId
                  AND (player_x_user_id IS NULL OR player_x_user_id <> :userId)
            )
            SELECT
                game_mode,
                COUNT(*) FILTER (WHERE (my_role = 'X' AND result = 'X_WIN') OR (my_role = 'O' AND result = 'O_WIN')) AS wins,
                COUNT(*) FILTER (WHERE (my_role = 'X' AND result = 'O_WIN') OR (my_role = 'O' AND result = 'X_WIN')) AS losses,
                COUNT(*) FILTER (WHERE result = 'DRAW') AS draws
            FROM user_matches
            WHERE (:includeDebug = true OR is_debug_modified = false)
            GROUP BY game_mode
            """;

    private static final String RECENT_MATCHES_SQL = """
            SELECT id, room_code, game_mode, ai_difficulty, my_role,
                   opponent_user_id, opponent_name, result, move_count,
                   is_debug_modified, ended_at
            FROM (
                SELECT id, room_code, game_mode, ai_difficulty,
                       'X' AS my_role,
                       player_o_user_id AS opponent_user_id,
                       player_o_name AS opponent_name,
                       result, move_count, is_debug_modified, ended_at
                FROM matches
                WHERE player_x_user_id = :userId
                UNION ALL
                SELECT id, room_code, game_mode, ai_difficulty,
                       'O' AS my_role,
                       player_x_user_id AS opponent_user_id,
                       player_x_name AS opponent_name,
                       result, move_count, is_debug_modified, ended_at
                FROM matches
                WHERE player_o_user_id = :userId
                  AND (player_x_user_id IS NULL OR player_x_user_id <> :userId)
            ) u
            ORDER BY ended_at DESC, id DESC
            LIMIT :limit OFFSET :offset
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final AuthService authService;
    private final boolean includeDebugMatchesInStats;

    public MatchHistoryService(
            NamedParameterJdbcTemplate jdbc,
            AuthService authService,
            @Value("${uttt.stats.include-debug-matches:false}") boolean includeDebugMatchesInStats) {
        this.jdbc = jdbc;
        this.authService = authService;
        this.includeDebugMatchesInStats = includeDebugMatchesInStats;
    }

    @Transactional
    public boolean recordCompletedRound(Room room, GameResult outcome) {
        if (room == null || !isRecordableOutcome(outcome)) {
            return false;
        }
        if (room.getPlayerXUserId() == null && room.getPlayerOUserId() == null) {
            return false;
        }

        GameMode mode = room.getGameMode() != null ? room.getGameMode() : GameMode.PVP;
        String xName = resolveSnapshotName(room, "X");
        String oName = resolveSnapshotName(room, "O");
        int moveCount = room.getGame() != null ? room.getGame().getMoveCount() : 0;
        int roundNumber = Math.max(1, room.getRoundNumber());

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("roomDbId", room.getDbId(), Types.BIGINT)
                .addValue("roomCode", room.getRoomId(), Types.VARCHAR)
                .addValue("roundNumber", roundNumber, Types.INTEGER)
                .addValue("gameMode", mode.name(), Types.VARCHAR)
                .addValue("aiDifficulty", room.getAiDifficulty() != null ? room.getAiDifficulty().name() : null, Types.VARCHAR)
                .addValue("aiRole", room.getAiRole(), Types.VARCHAR)
                .addValue("playerXUserId", room.getPlayerXUserId(), Types.OTHER)
                .addValue("playerOUserId", room.getPlayerOUserId(), Types.OTHER)
                .addValue("playerXName", truncateName(xName), Types.VARCHAR)
                .addValue("playerOName", truncateName(oName), Types.VARCHAR)
                .addValue("result", outcome.name(), Types.VARCHAR)
                .addValue("moveCount", moveCount, Types.INTEGER)
                .addValue("debugModified", room.isDebugModified(), Types.BOOLEAN)
                .addValue("endedAt", Timestamp.from(Instant.now()), Types.TIMESTAMP);

        int inserted = jdbc.update(INSERT_MATCH_SQL, params);
        if (inserted > 0) {
            log.info("Recorded match for room {} round {} (mode={}, result={}, debug={})",
                    room.getRoomId(), roundNumber, mode, outcome, room.isDebugModified());
            return true;
        }
        return false;
    }

    @Transactional(readOnly = true)
    public AccountSummaryDto getAccountSummary(UUID userId, Integer requestedLimit, Integer requestedOffset) {
        if (userId == null) {
            throw new AuthException("UNAUTHENTICATED", "Sign in to view account stats");
        }
        AuthUserDto user = authService.findUserDto(userId)
                .orElseThrow(() -> new AuthException("USER_NOT_FOUND", "Account not found"));

        int limit = normalizeLimit(requestedLimit);
        int offset = requestedOffset != null && requestedOffset > 0 ? requestedOffset : 0;

        AccountStatsDto stats = computeStats(userId);
        List<RawMatchRow> rows = fetchRecentRows(userId, limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = rows.subList(0, limit);
        }

        Set<UUID> opponentIds = new HashSet<>();
        for (RawMatchRow row : rows) {
            if (row.opponentUserId() != null) {
                opponentIds.add(row.opponentUserId());
            }
        }
        Map<UUID, UserEntity> opponents = authService.findUsersByIds(opponentIds);

        List<MatchHistoryItemDto> items = new ArrayList<>(rows.size());
        for (RawMatchRow row : rows) {
            UserEntity opponent = row.opponentUserId() != null ? opponents.get(row.opponentUserId()) : null;
            String opponentAvatar = opponent != null ? opponent.getAvatarUrl() : null;
            items.add(new MatchHistoryItemDto(
                    row.id(),
                    row.roomCode(),
                    row.gameMode(),
                    row.aiDifficulty(),
                    row.myRole(),
                    row.opponentName(),
                    opponentAvatar,
                    resolveOutcomeForRole(row.myRole(), row.result()),
                    row.moveCount(),
                    row.debugModified(),
                    row.endedAt() != null ? row.endedAt().toString() : null));
        }

        return new AccountSummaryDto(user, stats, items, hasMore);
    }

    private AccountStatsDto computeStats(UUID userId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId, Types.OTHER)
                .addValue("includeDebug", includeDebugMatchesInStats, Types.BOOLEAN);

        final int[] pvp = { 0, 0, 0 };
        final int[] ai = { 0, 0, 0 };

        jdbc.query(STATS_SQL, params, rs -> {
            String mode = rs.getString("game_mode");
            int wins = rs.getInt("wins");
            int losses = rs.getInt("losses");
            int draws = rs.getInt("draws");
            if (GameMode.AI.name().equals(mode)) {
                ai[0] = wins;
                ai[1] = losses;
                ai[2] = draws;
            } else if (GameMode.PVP.name().equals(mode)) {
                pvp[0] = wins;
                pvp[1] = losses;
                pvp[2] = draws;
            }
        });

        MatchStatsBucketDto pvpBucket = MatchStatsBucketDto.of(pvp[0], pvp[1], pvp[2]);
        MatchStatsBucketDto aiBucket = MatchStatsBucketDto.of(ai[0], ai[1], ai[2]);
        MatchStatsBucketDto overallBucket = MatchStatsBucketDto.of(
                pvp[0] + ai[0],
                pvp[1] + ai[1],
                pvp[2] + ai[2]);

        return new AccountStatsDto(overallBucket, pvpBucket, aiBucket);
    }

    private List<RawMatchRow> fetchRecentRows(UUID userId, int limit, int offset) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId, Types.OTHER)
                .addValue("limit", limit, Types.INTEGER)
                .addValue("offset", offset, Types.INTEGER);

        return jdbc.query(RECENT_MATCHES_SQL, params, (rs, rowNum) -> {
            String modeStr = rs.getString("game_mode");
            String diffStr = rs.getString("ai_difficulty");
            String resultStr = rs.getString("result");
            Timestamp endedTs = rs.getTimestamp("ended_at");
            return new RawMatchRow(
                    rs.getLong("id"),
                    rs.getString("room_code"),
                    GameMode.valueOf(modeStr),
                    diffStr != null ? AiDifficulty.valueOf(diffStr) : null,
                    rs.getString("my_role"),
                    rs.getObject("opponent_user_id", UUID.class),
                    rs.getString("opponent_name"),
                    GameResult.valueOf(resultStr),
                    rs.getInt("move_count"),
                    rs.getBoolean("is_debug_modified"),
                    endedTs != null ? endedTs.toInstant() : null);
        });
    }

    public static String formatAiDisplayName(AiDifficulty difficulty) {
        if (difficulty == null) {
            return "Computer";
        }
        String name = difficulty.name();
        return "Computer (" + name.charAt(0) + name.substring(1).toLowerCase() + ")";
    }

    private static String resolveSnapshotName(Room room, String role) {
        if (room.isAiGame() && role.equals(room.getAiRole())) {
            return formatAiDisplayName(room.getAiDifficulty());
        }
        String cached = "X".equals(role) ? room.getPlayerXDisplayName() : room.getPlayerODisplayName();
        if (cached != null && !cached.isBlank()) {
            return cached;
        }
        return "Guest";
    }

    private static String truncateName(String name) {
        if (name == null || name.isBlank()) {
            return "Guest";
        }
        return name.length() <= 64 ? name : name.substring(0, 64);
    }

    private static boolean isRecordableOutcome(GameResult outcome) {
        return outcome == GameResult.X_WIN || outcome == GameResult.O_WIN || outcome == GameResult.DRAW;
    }

    private static String resolveOutcomeForRole(String myRole, GameResult result) {
        if (result == GameResult.DRAW) {
            return "DRAW";
        }
        boolean won = ("X".equals(myRole) && result == GameResult.X_WIN)
                || ("O".equals(myRole) && result == GameResult.O_WIN);
        return won ? "WIN" : "LOSS";
    }

    private static int normalizeLimit(Integer requestedLimit) {
        if (requestedLimit == null || requestedLimit <= 0) {
            return DEFAULT_HISTORY_LIMIT;
        }
        return Math.min(requestedLimit, MAX_HISTORY_LIMIT);
    }

    private record RawMatchRow(
            long id,
            String roomCode,
            GameMode gameMode,
            AiDifficulty aiDifficulty,
            String myRole,
            UUID opponentUserId,
            String opponentName,
            GameResult result,
            int moveCount,
            boolean debugModified,
            Instant endedAt) {
    }
}
