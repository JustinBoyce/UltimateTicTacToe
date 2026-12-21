package com.uttt.utttapi.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.game.state.State;
import com.uttt.utttapi.room.GameResult;

class UltimateTicTacToeTest {

    @Test
    void rejectsMoveOnWrongBoardWithNull() {
        UltimateTicTacToe game = new UltimateTicTacToe();
        assertNotNull(game.makeMove(0, 0)); // next availableBoard is 0
        assertNull(game.makeMove(0, 1)); // wrong board must return null
        assertEquals(2, game.getState().getHistory().size());
    }

    @Test
    void rejectsOutOfBoundsIndices() {
        UltimateTicTacToe game = new UltimateTicTacToe();
        assertNull(game.makeMove(-1, 0));
        assertNull(game.makeMove(9, 0));
        assertNull(game.makeMove(0, -1));
        assertNull(game.makeMove(0, 9));
    }

    @Test
    void wildcardTiedBigSquareDoesNotThrowAndCountsForBothPlayers() {
        BoardState board = new BoardState();
        List<List<String>> squares = new ArrayList<>();
        for (int j = 0; j < 9; j++) {
            squares.add(new ArrayList<>(Collections.nCopies(9, null)));
        }
        // Board 2 is one square away from an X win (0,1 already X)
        squares.get(2).set(0, "X");
        squares.get(2).set(1, "X");
        board.setSquares(squares);
        // Meta-board has X at 0, wildcard "/" at 1, open at 2
        board.setBigSquares(new ArrayList<>(Arrays.asList("X", "/", null, null, null, null, null, null, null)));
        board.setAvailableBoard(2);
        board.setXIsNext(true);

        State state = new State();
        state.setHistory(new ArrayList<>(List.of(board)));

        UltimateTicTacToe game = new UltimateTicTacToe(state);
        State updated = game.makeMove(2, 2);
        assertNotNull(updated);
        assertEquals("X", updated.getHistory().getLast().getBigSquares().get(2));
        assertEquals(java.util.Optional.of(GameResult.X_WIN), GameOutcomeResolver.resolveOutcome(updated));
        // Game is now won, further moves rejected
        assertNull(game.makeMove(0, 3));
    }

    @Test
    void winningSubBoardSetsAvailableBoardToFour() {
        BoardState board = new BoardState();
        List<List<String>> squares = new ArrayList<>();
        for (int j = 0; j < 9; j++) {
            squares.add(new ArrayList<>(Collections.nCopies(9, null)));
        }
        squares.get(0).set(0, "X");
        squares.get(0).set(1, "X");
        board.setSquares(squares);
        board.setBigSquares(new ArrayList<>(Collections.nCopies(9, null)));
        board.setAvailableBoard(0);
        board.setXIsNext(true);

        State state = new State();
        state.setHistory(new ArrayList<>(List.of(board)));

        UltimateTicTacToe game = new UltimateTicTacToe(state);
        State updated = game.makeMove(2, 0);
        assertNotNull(updated);
        BoardState next = updated.getHistory().getLast();
        assertEquals("X", next.getBigSquares().get(0));
        assertEquals(4, next.getAvailableBoard());
    }

    @Test
    void tyingSubBoardMarksSlashAndDoesNotCrash() {
        BoardState board = new BoardState();
        List<List<String>> squares = new ArrayList<>();
        for (int j = 0; j < 9; j++) {
            squares.add(new ArrayList<>(Collections.nCopies(9, null)));
        }
        // X O X / X O O / O X .  -> square 8 ties board 0 (wait verify no win)
        // Row 0: X O X | Row 1: O X O | Row 2: O X null -> O@8 makes O win col/row? No:
        // Use: X X O / O O X / X O null -> X@8 gives diag 0,4,8? No 4=O.
        // Col 0: X,O,X; Col 1: X,O,O; Col 2: O,X,X -> no 3 in a row!
        squares.set(0, new ArrayList<>(Arrays.asList("X", "X", "O", "O", "O", "X", "X", "O", null)));
        board.setSquares(squares);
        board.setBigSquares(new ArrayList<>(Collections.nCopies(9, null)));
        board.setAvailableBoard(0);
        board.setXIsNext(true);

        State state = new State();
        state.setHistory(new ArrayList<>(List.of(board)));

        UltimateTicTacToe game = new UltimateTicTacToe(state);
        State updated = game.makeMove(8, 0);
        assertNotNull(updated);
        BoardState next = updated.getHistory().getLast();
        assertEquals("/", next.getBigSquares().get(0));
        assertEquals(8, next.getAvailableBoard());
    }

    @Test
    void undoLastMoveRevertsBothCompactBoardAndMaterializedHistory() {
        UltimateTicTacToe game = new UltimateTicTacToe();
        assertNotNull(game.makeMove(0, 4));
        assertNotNull(game.makeMove(1, 0));
        assertEquals(3, game.getHistorySize());
        assertEquals(3, game.getState().getHistory().size());

        BoardState stateAfterFirstMove = UltimateTicTacToe.copyBoardState(game.getState().getHistory().get(1));
        assertEquals(true, game.undoLastMove());
        assertEquals(2, game.getHistorySize());
        assertEquals(2, game.getState().getHistory().size());
        assertEquals(stateAfterFirstMove, game.getState().getHistory().getLast());
        assertEquals(stateAfterFirstMove, game.snapshotCompactBoard().toBoardState());
        assertEquals(false, game.isXNext());

        // Re-applying a different legal move after undo works cleanly
        assertNotNull(game.makeMove(2, 0));
        assertEquals(3, game.getHistorySize());
        assertEquals(true, game.isXNext());
    }
}
