package com.uttt.utttapi.game.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.uttt.utttapi.game.CompactBoard;
import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.room.GameResult;

class UtttAiEngineTest {

    private final UtttAiEngine engine = new UtttAiEngine();

    @Test
    void takesImmediateMetaWinViaWildcardSlash() {
        BoardState board = emptyBoardState();
        // Meta-board: X at 0, wildcard "/" at 1, open at 2
        board.setBigSquares(new ArrayList<>(Arrays.asList("X", "/", null, null, null, null, null, null, null)));
        board.getSquares().get(2).set(0, "X");
        board.getSquares().get(2).set(1, "X");
        board.setAvailableBoard(2);
        board.setXIsNext(true);

        for (AiDifficulty difficulty : List.of(AiDifficulty.MEDIUM, AiDifficulty.HARD)) {
            AiMove move = engine.chooseMove(board, difficulty);
            assertNotNull(move);
            assertEquals(2, move.boardIndex());
            assertEquals(2, move.squareIndex());
        }
    }

    @Test
    void blocksOpponentImmediateMetaWin() {
        BoardState board = emptyBoardState();
        // O is one move away from winning board 2 and thereby winning meta row (0,1,2)
        board.setBigSquares(new ArrayList<>(Arrays.asList("O", "O", null, null, null, null, null, null, null)));
        board.getSquares().get(2).set(0, "O");
        board.getSquares().get(2).set(1, "O");
        board.setAvailableBoard(2);
        board.setXIsNext(true);

        AiMove move = engine.chooseMove(board, AiDifficulty.HARD);
        assertNotNull(move);
        assertEquals(2, move.boardIndex());
        assertEquals(2, move.squareIndex());
    }

    @Test
    void returnsLegalMoveForAllDifficultiesOnOpeningBoard() {
        BoardState board = emptyBoardState();
        for (AiDifficulty difficulty : AiDifficulty.values()) {
            AiMove move = engine.chooseMove(board, difficulty);
            assertNotNull(move);
            assertTrue(move.boardIndex() >= 0 && move.boardIndex() <= 8);
            assertTrue(move.squareIndex() >= 0 && move.squareIndex() <= 8);
        }
    }

    @Test
    void mediumVarietyNeverPicksBlunderThatAllowsImmediateMetaWin() {
        BoardState board = emptyBoardState();
        // O owns boards 0, 1, 7; X owns boards 3, 5, 8 (no meta-win yet).
        // On board 2, O has 0 and 1, X has 6:
        //   - square 2: blocks O's only threat on board 2 and forces O onto board 2 (ONLY safe move)
        //   - squares 3, 4, 5, 7, 8: all send O to a closed board or board 4 (free move), so O plays (2,2) and wins immediately
        board.setBigSquares(new ArrayList<>(Arrays.asList("O", "O", null, "X", null, "X", null, "O", "X")));
        board.getSquares().get(2).set(0, "O");
        board.getSquares().get(2).set(1, "O");
        board.getSquares().get(2).set(6, "X");
        board.setAvailableBoard(2);
        board.setXIsNext(true);

        CompactBoard compact = CompactBoard.fromBoardState(board);
        // Repeat with multiple RNG seeds so variety sampling would surface any fail-low blunder leak
        for (int seed = 0; seed < 15; seed++) {
            AiMove move = engine.chooseMove(compact.copy(), AiDifficulty.MEDIUM, new Random(seed));
            assertNotNull(move);
            assertEquals(2, move.boardIndex());
            assertEquals(2, move.squareIndex(), "Medium variety picked a blunder on seed " + seed);
        }
    }

    @Test
    void ttMateScoreRoundTripsRelativeToPly() {
        int winAtPly4 = UtttEvaluator.WIN_SCORE - 6; // mate in 2 from ply 4
        int storedWin = UtttAiEngine.toTtScore(winAtPly4, 4);
        assertEquals(UtttEvaluator.WIN_SCORE - 4, UtttAiEngine.fromTtScore(storedWin, 2));

        int lossAtPly4 = -(UtttEvaluator.WIN_SCORE - 5); // mated in 1 from ply 4
        int storedLoss = UtttAiEngine.toTtScore(lossAtPly4, 4);
        assertEquals(-(UtttEvaluator.WIN_SCORE - 3), UtttAiEngine.fromTtScore(storedLoss, 2));

        assertEquals(125, UtttAiEngine.fromTtScore(UtttAiEngine.toTtScore(125, 4), 2));
    }

    @Test
    void hardConsistentlyBeatsEasy() {
        UtttAiEngine fastEngine = new UtttAiEngine(40_000_000L, 100_000_000L);
        Random rng = new Random(123L);
        int hardWins = 0;
        int games = 4;
        int[] legalBuf = new int[81];

        for (int g = 0; g < games; g++) {
            boolean hardIsX = (g % 2 == 0);
            CompactBoard board = new CompactBoard();
            while (board.getOutcome() == null) {
                AiDifficulty diff = (board.xIsNext() == hardIsX) ? AiDifficulty.HARD : AiDifficulty.EASY;
                AiMove move = fastEngine.chooseMove(board, diff, rng);
                assertNotNull(move);
                int count = board.generateLegalMoves(legalBuf);
                int encoded = CompactBoard.encodeMove(move.boardIndex(), move.squareIndex());
                boolean legal = false;
                for (int i = 0; i < count; i++) {
                    if (legalBuf[i] == encoded) {
                        legal = true;
                        break;
                    }
                }
                assertTrue(legal, "AI returned illegal move: " + move);
                board.applyMove(move.boardIndex(), move.squareIndex());
            }
            GameResult result = board.getOutcome();
            if ((hardIsX && result == GameResult.X_WIN) || (!hardIsX && result == GameResult.O_WIN)) {
                hardWins++;
            }
        }
        assertTrue(hardWins >= 3, "Expected Hard to beat Easy in at least 3/" + games + " games, got " + hardWins);
    }

    private static BoardState emptyBoardState() {
        BoardState board = new BoardState();
        List<List<String>> squares = new ArrayList<>();
        for (int j = 0; j < 9; j++) {
            squares.add(new ArrayList<>(Collections.nCopies(9, null)));
        }
        board.setSquares(squares);
        board.setBigSquares(new ArrayList<>(Collections.nCopies(9, null)));
        board.setAvailableBoard(4);
        board.setXIsNext(true);
        return board;
    }
}
