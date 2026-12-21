package com.uttt.utttapi.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.game.state.State;
import com.uttt.utttapi.room.GameResult;

public class UltimateTicTacToe {

    private CompactBoard initialBoard;
    private CompactBoard currentBoard;
    private BoardState customInitialBoardState;
    private final List<int[]> moves = new ArrayList<>();
    private final List<Integer> undoTokens = new ArrayList<>();
    private List<BoardState> legacyHistory;
    private State cachedState;

    public UltimateTicTacToe() {
        resetToInitial();
    }

    public UltimateTicTacToe(State persistedState) {
        replaceState(persistedState);
    }

    private UltimateTicTacToe(CompactBoard initialBoard, BoardState customInitialBoardState) {
        this.initialBoard = initialBoard;
        this.currentBoard = initialBoard.copy();
        this.customInitialBoardState = customInitialBoardState;
    }

    /**
     * Reconstructs a game directly from a compact v2 move log without materializing full
     * {@link BoardState} history snapshots until {@link #getState()} is requested.
     */
    public static UltimateTicTacToe fromCompactMoves(BoardState customInitial, List<int[]> persistedMoves) {
        CompactBoard start = customInitial == null
                ? new CompactBoard()
                : CompactBoard.fromBoardState(customInitial);
        BoardState normalizedCustomInitial = (customInitial == null || start.isInitial())
                ? null
                : copyBoardState(customInitial);
        UltimateTicTacToe game = new UltimateTicTacToe(start, normalizedCustomInitial);

        if (persistedMoves != null) {
            for (int[] move : persistedMoves) {
                if (move == null || move.length != 2) {
                    throw new IllegalStateException("Malformed persisted move entry in game_state");
                }
                int squareIndex = move[0];
                int boardIndex = move[1];
                if (!game.currentBoard.isLegalMove(boardIndex, squareIndex)) {
                    throw new IllegalStateException(
                            "Failed to replay persisted move [" + squareIndex + ", " + boardIndex + "]");
                }
                int undoToken = game.currentBoard.applyMove(boardIndex, squareIndex);
                game.moves.add(new int[] { squareIndex, boardIndex });
                game.undoTokens.add(undoToken);
            }
        }
        return game;
    }

    public void replaceState(State newState) {
        if (newState == null || newState.getHistory() == null || newState.getHistory().isEmpty()) {
            resetToInitial();
            return;
        }

        List<BoardState> history = newState.getHistory();
        BoardState first = history.get(0);
        if (first == null || first.getSquares() == null || first.getBigSquares() == null) {
            adoptLegacyHistory(history);
            return;
        }

        CompactBoard start = CompactBoard.fromBoardState(first);
        if (!first.equals(start.toBoardState())) {
            adoptLegacyHistory(history);
            return;
        }

        CompactBoard replay = start.copy();
        List<int[]> extractedMoves = new ArrayList<>(Math.max(0, history.size() - 1));
        List<Integer> extractedTokens = new ArrayList<>(Math.max(0, history.size() - 1));

        for (int i = 1; i < history.size(); i++) {
            BoardState prev = history.get(i - 1);
            BoardState curr = history.get(i);
            int[] move = diffSingleMove(prev, curr);
            if (move == null || !replay.isLegalMove(move[1], move[0])) {
                adoptLegacyHistory(history);
                return;
            }
            int undoToken = replay.applyMove(move[1], move[0]);
            if (!curr.equals(replay.toBoardState())) {
                adoptLegacyHistory(history);
                return;
            }
            extractedMoves.add(move);
            extractedTokens.add(undoToken);
        }

        this.initialBoard = start;
        this.currentBoard = replay;
        this.customInitialBoardState = start.isInitial() ? null : copyBoardState(first);
        this.moves.clear();
        this.moves.addAll(extractedMoves);
        this.undoTokens.clear();
        this.undoTokens.addAll(extractedTokens);
        this.legacyHistory = null;
        this.cachedState = null;
    }

    public State getState() {
        if (this.cachedState != null) {
            return this.cachedState;
        }
        State materialized = new State();
        if (this.legacyHistory != null) {
            materialized.setHistory(copyHistory(this.legacyHistory));
        } else {
            List<BoardState> history = new ArrayList<>(this.moves.size() + 1);
            CompactBoard replay = this.initialBoard.copy();
            history.add(this.customInitialBoardState != null
                    ? copyBoardState(this.customInitialBoardState)
                    : replay.toBoardState());
            for (int[] move : this.moves) {
                replay.applyMove(move[1], move[0]);
                history.add(replay.toBoardState());
            }
            materialized.setHistory(history);
        }
        this.cachedState = materialized;
        return materialized;
    }

    public void applyAlmostWonTestState() {
        BoardState presetState = new BoardState();
        presetState.setSquares(buildAlmostWonSquares());
        presetState.setBigSquares(new ArrayList<>(Arrays.asList(null, null, null, "X", null, "O", "X", null, "O")));
        presetState.setAvailableBoard(CompactBoard.FREE_BOARD);
        presetState.setXIsNext(false);

        CompactBoard presetCompact = CompactBoard.fromBoardState(presetState);
        this.initialBoard = presetCompact;
        this.currentBoard = presetCompact.copy();
        this.customInitialBoardState = copyBoardState(presetState);
        this.moves.clear();
        this.undoTokens.clear();
        this.legacyHistory = null;
        this.cachedState = null;
    }

    public State setAlmostWonTestState() {
        applyAlmostWonTestState();
        return getState();
    }

    /**
     * Applies a legal move in O(1) time without materializing {@link State} history unless it has
     * already been materialized.
     */
    public boolean applyMove(int squareIndex, int boardIndex) {
        if (!this.currentBoard.isLegalMove(boardIndex, squareIndex)) {
            return false;
        }

        int undoToken = this.currentBoard.applyMove(boardIndex, squareIndex);
        this.moves.add(new int[] { squareIndex, boardIndex });
        this.undoTokens.add(undoToken);

        if (this.legacyHistory != null) {
            BoardState nextBoard = this.currentBoard.toBoardState();
            this.legacyHistory.add(nextBoard);
            if (this.cachedState != null) {
                this.cachedState.getHistory().add(copyBoardState(nextBoard));
            }
        } else if (this.cachedState != null) {
            this.cachedState.getHistory().add(this.currentBoard.toBoardState());
        }

        return true;
    }

    // Index: left -> right, top -> bottom
    public State makeMove(int squareIndex, int boardIndex) {
        if (!applyMove(squareIndex, boardIndex)) {
            return null;
        }
        return getState();
    }

    /**
     * Reverts the most recently applied move in O(1) time (used for persistence rollback).
     */
    public boolean undoLastMove() {
        if (this.moves.isEmpty()) {
            return false;
        }
        int[] lastMove = this.moves.removeLast();
        int undoToken = this.undoTokens.removeLast();
        this.currentBoard.undoMove(lastMove[1], lastMove[0], undoToken);

        if (this.legacyHistory != null && this.legacyHistory.size() > 1) {
            this.legacyHistory.removeLast();
        }
        if (this.cachedState != null && this.cachedState.getHistory().size() > 1) {
            this.cachedState.getHistory().removeLast();
        }
        return true;
    }

    public boolean isXNext() {
        return this.currentBoard.xIsNext();
    }

    public int getAvailableBoard() {
        return this.currentBoard.availableBoard();
    }

    public int getMoveCount() {
        return this.legacyHistory != null ? Math.max(0, this.legacyHistory.size() - 1) : this.moves.size();
    }

    public int getHistorySize() {
        return this.legacyHistory != null ? this.legacyHistory.size() : this.moves.size() + 1;
    }

    public CompactBoard snapshotCompactBoard() {
        return this.currentBoard.copy();
    }

    public Optional<GameResult> resolveOutcome() {
        return Optional.ofNullable(this.currentBoard.getOutcome());
    }

    public boolean hasLegacyHistory() {
        return this.legacyHistory != null;
    }

    public BoardState getCustomInitialBoardStateCopy() {
        return this.customInitialBoardState != null ? copyBoardState(this.customInitialBoardState) : null;
    }

    public List<int[]> getMovesCopy() {
        List<int[]> copy = new ArrayList<>(this.moves.size());
        for (int[] move : this.moves) {
            copy.add(new int[] { move[0], move[1] });
        }
        return copy;
    }

    public static BoardState createInitialBoardState() {
        return new CompactBoard().toBoardState();
    }

    private void resetToInitial() {
        this.initialBoard = new CompactBoard();
        this.currentBoard = new CompactBoard();
        this.customInitialBoardState = null;
        this.moves.clear();
        this.undoTokens.clear();
        this.legacyHistory = null;
        this.cachedState = null;
    }

    private void adoptLegacyHistory(List<BoardState> history) {
        this.legacyHistory = copyHistory(history);
        this.initialBoard = CompactBoard.fromBoardState(history.get(0));
        this.currentBoard = CompactBoard.fromBoardState(history.getLast());
        this.customInitialBoardState = null;
        this.moves.clear();
        this.undoTokens.clear();
        this.cachedState = null;
    }

    private static List<List<String>> buildAlmostWonSquares() {
        List<List<String>> squares = new ArrayList<>();
        squares.add(new ArrayList<>(Arrays.asList("X", null, null, null, "X", null, null, null, null)));
        squares.add(new ArrayList<>(Collections.nCopies(9, null)));
        squares.add(new ArrayList<>(Arrays.asList(null, null, null, null, "O", null, "O", null, null)));
        squares.add(new ArrayList<>(Arrays.asList(null, null, null, "X", "X", "X", null, null, null)));
        squares.add(new ArrayList<>(Collections.nCopies(9, null)));
        squares.add(new ArrayList<>(Arrays.asList(null, null, null, "O", "O", "O", null, null, null)));
        squares.add(new ArrayList<>(Arrays.asList(null, null, "X", null, "X", null, "X", null, null)));
        squares.add(new ArrayList<>(Collections.nCopies(9, null)));
        squares.add(new ArrayList<>(Arrays.asList("O", null, null, null, "O", null, null, null, "O")));
        return squares;
    }

    /**
     * Finds the single newly placed cell {@code [squareIndex, boardIndex]} between consecutive boards.
     * Returns {@code null} if the diff is not a single placement.
     */
    public static int[] diffSingleMove(BoardState prev, BoardState curr) {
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

    public static List<BoardState> copyHistory(List<BoardState> history) {
        List<BoardState> copy = new ArrayList<>(history.size());
        for (BoardState bs : history) {
            copy.add(copyBoardState(bs));
        }
        return copy;
    }

    public static BoardState copyBoardState(BoardState src) {
        if (src == null) {
            return null;
        }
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
