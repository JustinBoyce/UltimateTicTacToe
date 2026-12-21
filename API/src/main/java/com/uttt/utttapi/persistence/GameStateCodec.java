package com.uttt.utttapi.persistence;

import java.util.ArrayList;
import java.util.List;

import com.uttt.utttapi.game.CompactBoard;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.game.state.State;

/**
 * Losslessly encodes game state into compact move-log {@link PersistedGameState} (v2)
 * and decodes both v2 and legacy v1 {@code {"history": [...]}} JSONB rows back into
 * {@link UltimateTicTacToe} or {@link State}.
 */
public final class GameStateCodec {

    private GameStateCodec() {
    }

    /**
     * O(1) encoding directly from an active {@link UltimateTicTacToe} game without diffing or
     * replaying historical {@link BoardState} snapshots.
     */
    public static PersistedGameState encode(UltimateTicTacToe game) {
        if (game == null) {
            return PersistedGameState.compact(null, List.of());
        }
        if (game.hasLegacyHistory()) {
            return PersistedGameState.legacy(UltimateTicTacToe.copyHistory(game.getState().getHistory()));
        }
        return PersistedGameState.compact(game.getCustomInitialBoardStateCopy(), game.getMovesCopy());
    }

    public static PersistedGameState encode(State state) {
        if (state == null || state.getHistory() == null || state.getHistory().isEmpty()) {
            return PersistedGameState.compact(null, List.of());
        }

        List<BoardState> history = state.getHistory();
        BoardState first = history.get(0);
        if (first == null || first.getSquares() == null || first.getBigSquares() == null) {
            return PersistedGameState.legacy(UltimateTicTacToe.copyHistory(history));
        }

        CompactBoard start = CompactBoard.fromBoardState(first);
        if (!first.equals(start.toBoardState())) {
            return PersistedGameState.legacy(UltimateTicTacToe.copyHistory(history));
        }

        BoardState customInitial = start.isInitial() ? null : UltimateTicTacToe.copyBoardState(first);
        CompactBoard replay = start.copy();
        List<int[]> moves = new ArrayList<>(Math.max(0, history.size() - 1));

        for (int i = 1; i < history.size(); i++) {
            BoardState prev = history.get(i - 1);
            BoardState curr = history.get(i);
            int[] move = UltimateTicTacToe.diffSingleMove(prev, curr);
            if (move == null || !replay.isLegalMove(move[1], move[0])) {
                return PersistedGameState.legacy(UltimateTicTacToe.copyHistory(history));
            }
            replay.applyMove(move[1], move[0]);
            if (!curr.equals(replay.toBoardState())) {
                return PersistedGameState.legacy(UltimateTicTacToe.copyHistory(history));
            }
            moves.add(move);
        }

        return PersistedGameState.compact(customInitial, moves);
    }

    public static UltimateTicTacToe decodeToGame(PersistedGameState persisted) {
        if (persisted == null) {
            return new UltimateTicTacToe();
        }

        if (Integer.valueOf(PersistedGameState.FORMAT_VERSION_COMPACT).equals(persisted.getV())
                || persisted.getMoves() != null) {
            return UltimateTicTacToe.fromCompactMoves(persisted.getInitial(), persisted.getMoves());
        }

        if (persisted.getHistory() != null && !persisted.getHistory().isEmpty()) {
            State legacyState = new State();
            legacyState.setHistory(UltimateTicTacToe.copyHistory(persisted.getHistory()));
            return new UltimateTicTacToe(legacyState);
        }

        return new UltimateTicTacToe();
    }

    public static State decode(PersistedGameState persisted) {
        return decodeToGame(persisted).getState();
    }
}
