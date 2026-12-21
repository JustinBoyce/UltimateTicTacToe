package com.uttt.utttapi.persistence;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.uttt.utttapi.game.state.BoardState;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Compact JSONB representation of game state stored in {@code rooms.game_state}.
 *
 * <ul>
 *   <li>v2 (current): {@code {"v":2,"moves":[[sq,bd],...]}} (plus optional {@code "initial"} for non-standard presets).</li>
 *   <li>v1 (legacy): {@code {"history":[...]}} retained for backwards-compatible reads and lossless fallback.</li>
 * </ul>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PersistedGameState {

    public static final int FORMAT_VERSION_COMPACT = 2;

    private Integer v;
    private BoardState initial;
    private List<int[]> moves;
    private List<BoardState> history;

    public static PersistedGameState compact(BoardState customInitial, List<int[]> moves) {
        return new PersistedGameState(FORMAT_VERSION_COMPACT, customInitial, moves, null);
    }

    public static PersistedGameState legacy(List<BoardState> history) {
        return new PersistedGameState(null, null, null, history);
    }

    @Override
    public String toString() {
        int moveCount = moves == null ? 0 : moves.size();
        int legacyHistorySize = history == null ? 0 : history.size();
        return "PersistedGameState(v=" + v
                + ", moves=" + moveCount
                + ", hasInitial=" + (initial != null)
                + ", legacyHistorySize=" + legacyHistorySize + ")";
    }
}
