package com.uttt.utttapi.game.ai;

import com.uttt.utttapi.game.CompactBoard;

/**
 * Heuristic evaluator for {@link CompactBoard} tuned to this repository's house rules:
 * <ul>
 *   <li>Tied sub-boards ({@code "/"}) count as wildcards for BOTH X and O in meta-board lines.</li>
 *   <li>{@code availableBoard == 4} gives the side to move a free move on any unfinished board.</li>
 * </ul>
 * Scores are returned from the perspective of the side to move (Negamax convention).
 */
public final class UtttEvaluator {

    public static final int WIN_SCORE = 100_000;

    // Positional weights for the 3x3 meta-board and sub-boards (center > corners > edges)
    private static final int[] BOARD_WEIGHTS = {
        30, 20, 30,
        20, 45, 20,
        30, 20, 30
    };

    private static final int[] SQUARE_WEIGHTS = {
        3, 1, 3,
        1, 5, 1,
        3, 1, 3
    };

    private UtttEvaluator() {
    }

    /**
     * Evaluates a non-terminal position from the perspective of {@code board.xIsNext()}.
     */
    public static int evaluate(CompactBoard board) {
        int bigX = board.bigX();
        int bigO = board.bigO();
        int bigDraw = board.bigDraw();
        int xEffectiveBig = bigX | bigDraw;
        int oEffectiveBig = bigO | bigDraw;
        int closed = board.bigClosed();

        int scoreX = 0;

        // 1. Owned sub-boards (center > corners > edges)
        for (int b = 0; b < 9; b++) {
            int bit = 1 << b;
            int bw = BOARD_WEIGHTS[b];
            if ((bigX & bit) != 0) {
                scoreX += bw * 10;
            } else if ((bigO & bit) != 0) {
                scoreX -= bw * 10;
            } else if ((bigDraw & bit) == 0) {
                // Local sub-board progress, scaled by board importance
                int local = evaluateSubBoard(board.xMask(b), board.oMask(b));
                scoreX += (local * bw) / 30;
            }
        }

        // 2. Meta-board line control (treating "/" wildcards as matching both players!)
        int xMetaTwoInRow = 0;
        int oMetaTwoInRow = 0;
        for (int winMask : CompactBoard.WIN_MASKS) {
            boolean xBlocked = (bigO & winMask) != 0;
            boolean oBlocked = (bigX & winMask) != 0;

            if (!xBlocked) {
                int count = Integer.bitCount(xEffectiveBig & winMask);
                if (count == 2) {
                    xMetaTwoInRow++;
                    // Slightly extra value if the open square is unclosed (playable)
                    int openBit = winMask & ~closed;
                    if (openBit != 0) {
                        scoreX += 260;
                        int openBoard = Integer.numberOfTrailingZeros(openBit);
                        // Bonus for having threats inside the critical board
                        scoreX += countTwoInRows(board.xMask(openBoard), board.oMask(openBoard)) * 45;
                    }
                } else if (count == 1) {
                    scoreX += 40;
                }
            }

            if (!oBlocked) {
                int count = Integer.bitCount(oEffectiveBig & winMask);
                if (count == 2) {
                    oMetaTwoInRow++;
                    int openBit = winMask & ~closed;
                    if (openBit != 0) {
                        scoreX -= 260;
                        int openBoard = Integer.numberOfTrailingZeros(openBit);
                        scoreX -= countTwoInRows(board.oMask(openBoard), board.xMask(openBoard)) * 45;
                    }
                } else if (count == 1) {
                    scoreX -= 40;
                }
            }
        }

        // Double-threat (fork) bonus on the meta-board
        if (xMetaTwoInRow >= 2) {
            scoreX += 180;
        }
        if (oMetaTwoInRow >= 2) {
            scoreX -= 180;
        }

        // 3. Free-move advantage (availableBoard == 4 lets the side to move play anywhere)
        boolean xIsNext = board.xIsNext();
        int availableBoard = board.availableBoard();
        if (availableBoard == CompactBoard.FREE_BOARD) {
            int freeMoveBonus = 55;
            scoreX += xIsNext ? freeMoveBonus : -freeMoveBonus;
        } else {
            // Slight penalty for being forced into a board where opponent has a local advantage
            int target = availableBoard;
            if ((closed & (1 << target)) == 0) {
                if (xIsNext && countTwoInRows(board.oMask(target), board.xMask(target)) > 0) {
                    scoreX -= 25;
                } else if (!xIsNext && countTwoInRows(board.xMask(target), board.oMask(target)) > 0) {
                    scoreX += 25;
                }
            }
        }

        return xIsNext ? scoreX : -scoreX;
    }

    private static int evaluateSubBoard(int xMask, int oMask) {
        int score = 0;

        // Positional square weights
        int xm = xMask;
        while (xm != 0) {
            int s = Integer.numberOfTrailingZeros(xm);
            score += SQUARE_WEIGHTS[s] * 3;
            xm &= xm - 1;
        }
        int om = oMask;
        while (om != 0) {
            int s = Integer.numberOfTrailingZeros(om);
            score -= SQUARE_WEIGHTS[s] * 3;
            om &= om - 1;
        }

        // Unblocked 2-in-a-row threats
        for (int winMask : CompactBoard.WIN_MASKS) {
            if ((oMask & winMask) == 0 && Integer.bitCount(xMask & winMask) == 2) {
                score += 45;
            } else if ((xMask & winMask) == 0 && Integer.bitCount(oMask & winMask) == 2) {
                score -= 45;
            }
        }

        return score;
    }

    private static int countTwoInRows(int mine, int opp) {
        int count = 0;
        for (int winMask : CompactBoard.WIN_MASKS) {
            if ((opp & winMask) == 0 && Integer.bitCount(mine & winMask) == 2) {
                count++;
            }
        }
        return count;
    }
}
