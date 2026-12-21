package com.uttt.utttapi.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.game.state.State;

/**
 * Losslessly encodes {@link State} into compact move-log {@link PersistedGameState} (v2)
 * and decodes both v2 and legacy v1 {@code {"history": [...]}} JSONB rows back into full {@link State}.
 */
public final class GameStateCodec {

    private static final BoardState STANDARD_INITIAL = UltimateTicTacToe.createInitialBoardState();

    private GameStateCodec() {
    }

    public static PersistedGameState encode(State state) {
        if (state == null || state.getHistory() == null || state.getHistory().isEmpty()) {
            return PersistedGameState.compact(null, List.of());
        }

        List<BoardState> history = state.getHistory();
        BoardState first = history.get(0);
        if (first == null || first.getSquares() == null || first.getBigSquares() == null) {
            return PersistedGameState.legacy(copyHistory(history));
        }

        boolean isStandardStart = STANDARD_INITIAL.equals(first);
        BoardState customInitial = isStandardStart ? null : copyBoardState(first);

        UltimateTicTacToe replay = newGameFromInitial(customInitial);
        List<int[]> moves = new ArrayList<>(Math.max(0, history.size() - 1));

        for (int i = 1; i < history.size(); i++) {
            BoardState prev = history.get(i - 1);
            BoardState curr = history.get(i);
            int[] move = diffSingleMove(prev, curr);
            if (move == null) {
                return PersistedGameState.legacy(copyHistory(history));
            }
            State stepped = replay.makeMove(move[0], move[1]);
            if (stepped == null || !curr.equals(stepped.getHistory().getLast())) {
                return PersistedGameState.legacy(copyHistory(history));
            }
            moves.add(move);
        }

        return PersistedGameState.compact(customInitial, moves);
    }

    public static State decode(PersistedGameState persisted) {
        if (persisted == null) {
            return new UltimateTicTacToe().getState();
        }

        if (Integer.valueOf(PersistedGameState.FORMAT_VERSION_COMPACT).equals(persisted.getV())
                || persisted.getMoves() != null) {
            UltimateTicTacToe game = newGameFromInitial(persisted.getInitial());
            List<int[]> moves = persisted.getMoves();
            if (moves != null) {
                for (int[] move : moves) {
                    if (move == null || move.length != 2) {
                        throw new IllegalStateException("Malformed persisted move entry in game_state");
                    }
                    State stepped = game.makeMove(move[0], move[1]);
                    if (stepped == null) {
                        throw new IllegalStateException(
                                "Failed to replay persisted move [" + move[0] + ", " + move[1] + "]");
                    }
                }
            }
            return game.getState();
        }

        if (persisted.getHistory() != null && !persisted.getHistory().isEmpty()) {
            State legacyState = new State();
            legacyState.setHistory(copyHistory(persisted.getHistory()));
            return legacyState;
        }

        return new UltimateTicTacToe().getState();
    }

    private static UltimateTicTacToe newGameFromInitial(BoardState customInitial) {
        if (customInitial == null) {
            return new UltimateTicTacToe();
        }
        State initialState = new State();
        List<BoardState> hist = new ArrayList<>();
        hist.add(copyBoardState(customInitial));
        initialState.setHistory(hist);
        return new UltimateTicTacToe(initialState);
    }

    /**
     * Finds the single newly placed cell {@code [squareIndex, boardIndex]} between consecutive boards.
     * Returns {@code null} if the diff is not a single placement.
     */
    private static int[] diffSingleMove(BoardState prev, BoardState curr) {
        if (prev == null || curr == null || prev.getSquares() == null || curr.getSquares() == null) {
            return null;
        }
        List<List<String>> prevSquares = prev.getSquares();
        List<List<String>> currSquares = curr.getSquares();
        if (prevSquares.size() != 9 || currSquares.size() != 9) {
            return null;
        }

        int foundBoard = -1;
        int foundSquare = -1;
        for (int b = 0; b < 9; b++) {
            List<String> prevBoard = prevSquares.get(b);
            List<String> currBoard = currSquares.get(b);
            if (prevBoard == null || currBoard == null || prevBoard.size() != 9 || currBoard.size() != 9) {
                return null;
            }
            for (int s = 0; s < 9; s++) {
                String before = prevBoard.get(s);
                String after = currBoard.get(s);
                if (!Objects.equals(before, after)) {
                    if (before != null || after == null || foundBoard != -1) {
                        return null;
                    }
                    foundBoard = b;
                    foundSquare = s;
                }
            }
        }

        return foundBoard >= 0 ? new int[] { foundSquare, foundBoard } : null;
    }

    private static List<BoardState> copyHistory(List<BoardState> history) {
        List<BoardState> copy = new ArrayList<>(history.size());
        for (BoardState bs : history) {
            copy.add(copyBoardState(bs));
        }
        return copy;
    }

    private static BoardState copyBoardState(BoardState src) {
        List<List<String>> squaresCopy = null;
        if (src.getSquares() != null) {
            squaresCopy = new ArrayList<>(src.getSquares().size());
            for (List<String> board : src.getSquares()) {
                squaresCopy.add(board != null ? new ArrayList<>(board) : null);
            }
        }
        List<String> bigSquaresCopy = src.getBigSquares() != null ? new ArrayList<>(src.getBigSquares()) : null;
        return new BoardState(squaresCopy, bigSquaresCopy, src.getAvailableBoard(), src.getXIsNext());
    }
}
