package com.uttt.utttapi.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.room.GameResult;

class CompactBoardTest {

    @Test
    void differentialMatchesUltimateTicTacToeAcrossRandomGames() {
        Random rng = new Random(42L);
        int[] moves = new int[81];

        for (int gameIdx = 0; gameIdx < 300; gameIdx++) {
            UltimateTicTacToe refGame = new UltimateTicTacToe();
            CompactBoard compact = new CompactBoard();

            for (int ply = 0; ply < 81; ply++) {
                BoardState refBoard = refGame.getState().getHistory().getLast();
                CompactBoard rebuilt = CompactBoard.fromBoardState(refBoard);

                assertTrue(compact.samePosition(rebuilt),
                        "Position mismatch at game " + gameIdx + " ply " + ply);
                assertEquals(rebuilt.hash(), compact.hash(),
                        "Zobrist hash mismatch at game " + gameIdx + " ply " + ply);
                assertEquals(refBoard, compact.toBoardState(),
                        "toBoardState round-trip mismatch at game " + gameIdx + " ply " + ply);
                assertEquals(refBoard.getAvailableBoard(), compact.availableBoard(),
                        "availableBoard mismatch at game " + gameIdx + " ply " + ply);
                assertEquals(refBoard.getXIsNext(), compact.xIsNext(),
                        "xIsNext mismatch at game " + gameIdx + " ply " + ply);

                GameResult refOutcome = GameOutcomeResolver.resolveOutcome(refGame.getState()).orElse(null);
                GameResult compactOutcome = compact.getOutcome();
                assertEquals(refOutcome, compactOutcome,
                        "Outcome mismatch at game " + gameIdx + " ply " + ply);
                assertEquals(refOutcome, refGame.resolveOutcome().orElse(null),
                        "UltimateTicTacToe.resolveOutcome mismatch at game " + gameIdx + " ply " + ply);

                int count = compact.generateLegalMoves(moves);
                if (refOutcome != null) {
                    assertEquals(0, count, "Expected no legal moves on terminal board");
                    break;
                }

                // Verify undo preserves exact hash and state
                int chosenEncoded = moves[rng.nextInt(count)];
                int b = CompactBoard.decodeBoard(chosenEncoded);
                int s = CompactBoard.decodeSquare(chosenEncoded);
                assertTrue(compact.isLegalMove(b, s));

                long hashBefore = compact.hash();
                int availBefore = compact.availableBoard();
                boolean turnBefore = compact.xIsNext();
                int undo = compact.applyMove(b, s);
                compact.undoMove(b, s, undo);
                assertEquals(hashBefore, compact.hash(), "Hash mismatch after undo");
                assertEquals(availBefore, compact.availableBoard(), "availableBoard mismatch after undo");
                assertEquals(turnBefore, compact.xIsNext(), "xIsNext mismatch after undo");

                // Spot-check bigSquares and isLegalMove parity with generateLegalMoves
                List<String> refBig = refBoard.getBigSquares();
                Set<Integer> compactMoves = new HashSet<>();
                for (int i = 0; i < count; i++) {
                    compactMoves.add(moves[i]);
                }
                for (int bi = 0; bi < 9; bi++) {
                    String val = refBig.get(bi);
                    int bit = 1 << bi;
                    assertEquals("X".equals(val), (compact.bigX() & bit) != 0);
                    assertEquals("O".equals(val), (compact.bigO() & bit) != 0);
                    assertEquals("/".equals(val), (compact.bigDraw() & bit) != 0);
                    for (int si = 0; si < 9; si++) {
                        assertEquals(compactMoves.contains(CompactBoard.encodeMove(bi, si)),
                                compact.isLegalMove(bi, si),
                                "isLegalMove mismatch at b=" + bi + " s=" + si);
                    }
                }

                // Apply chosen move to both implementations
                assertNotNull(refGame.makeMove(s, b),
                        "Reference game rejected compact-legal move b=" + b + " s=" + s);
                compact.applyMove(b, s);
            }
        }
    }

    @Test
    void isLegalMoveRejectsOutOfBoundsAndOccupiedAndWrongBoard() {
        CompactBoard board = new CompactBoard();
        assertTrue(board.isInitial());
        assertFalse(board.isLegalMove(-1, 0));
        assertFalse(board.isLegalMove(9, 0));
        assertFalse(board.isLegalMove(0, -1));
        assertFalse(board.isLegalMove(0, 9));

        assertTrue(board.isLegalMove(0, 1));
        board.applyMove(0, 1); // forces next player to board 1
        assertFalse(board.isInitial());
        assertFalse(board.isLegalMove(0, 1));
        assertFalse(board.isLegalMove(0, 2));
        assertTrue(board.isLegalMove(1, 0));
    }

    @Test
    void resolveMetaOutcomePrefersXBeforeOWhenWildcardsCompleteBothLines() {
        // Row 0: X, /, X -> X wins; Row 2: O, /, O -> O also has a line; X must take precedence
        List<String> bigSquares = Arrays.asList("X", "/", "X", null, null, null, "O", "/", "O");
        assertEquals(GameResult.X_WIN, CompactBoard.resolveMetaOutcome(bigSquares));
        assertNull(CompactBoard.resolveMetaOutcome(null));
        assertNull(CompactBoard.resolveMetaOutcome(List.of("X", "X")));
    }
}
