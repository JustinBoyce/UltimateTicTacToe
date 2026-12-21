package com.uttt.utttapi.game.ai;

import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

import com.uttt.utttapi.game.CompactBoard;
import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.room.GameResult;

/**
 * Pure-Java AI engine supporting Easy, Medium, and Hard difficulties for Ultimate Tic Tac Toe.
 * Uses iterative-deepening Negamax with Alpha-Beta pruning, move ordering, and a bounded
 * Zobrist transposition table.
 */
public final class UtttAiEngine {

    private static final int INF = 1_000_000;
    private static final int MATE_THRESHOLD = UtttEvaluator.WIN_SCORE - 1_000;
    private static final int MEDIUM_VARIETY_MARGIN = 35;
    private static final int TT_SIZE = 1 << 16; // 65,536 entries (~1.25 MB per search)
    private static final int TT_MASK = TT_SIZE - 1;

    private static final byte TT_EXACT = 0;
    private static final byte TT_LOWER = 1;
    private static final byte TT_UPPER = 2;

    private static final int[] SQUARE_ORDER_BONUS = {
        3, 1, 3,
        1, 2, 1, // Center square gives opponent free move (availableBoard=4), so keep slightly below corners
        3, 1, 3
    };

    private static final long MEDIUM_TIME_BUDGET_NANOS = 150_000_000L; // 150 ms
    private static final int MEDIUM_MAX_DEPTH = 4;

    private static final long HARD_TIME_BUDGET_NANOS = 650_000_000L; // 650 ms
    private static final int HARD_MAX_DEPTH = 12;

    private final long mediumTimeBudgetNanos;
    private final long hardTimeBudgetNanos;

    public UtttAiEngine() {
        this(MEDIUM_TIME_BUDGET_NANOS, HARD_TIME_BUDGET_NANOS);
    }

    UtttAiEngine(long mediumTimeBudgetNanos, long hardTimeBudgetNanos) {
        this.mediumTimeBudgetNanos = mediumTimeBudgetNanos;
        this.hardTimeBudgetNanos = hardTimeBudgetNanos;
    }

    public AiMove chooseMove(BoardState boardState, AiDifficulty difficulty) {
        return chooseMove(CompactBoard.fromBoardState(boardState), difficulty, ThreadLocalRandom.current());
    }

    public AiMove chooseMove(CompactBoard board, AiDifficulty difficulty, Random rng) {
        int[] moves = new int[81];
        int moveCount = board.generateLegalMoves(moves);
        if (moveCount == 0) {
            return null;
        }
        if (moveCount == 1) {
            return toAiMove(moves[0]);
        }

        AiDifficulty effective = difficulty != null ? difficulty : AiDifficulty.MEDIUM;
        return switch (effective) {
            case EASY -> chooseEasyMove(board, moves, moveCount, rng);
            case MEDIUM -> searchWithBudget(board, moves, moveCount, MEDIUM_MAX_DEPTH, mediumTimeBudgetNanos, true, rng);
            case HARD -> searchWithBudget(board, moves, moveCount, HARD_MAX_DEPTH, hardTimeBudgetNanos, false, rng);
        };
    }

    private AiMove chooseEasyMove(CompactBoard board, int[] moves, int moveCount, Random rng) {
        // Always take a random move ~70% of the time so beginners can beat Easy
        if (rng.nextDouble() < 0.70) {
            return toAiMove(moves[rng.nextInt(moveCount)]);
        }
        boolean forX = board.xIsNext();
        int bestMove = moves[0];
        int bestPriority = -1;
        for (int i = 0; i < moveCount; i++) {
            int m = moves[i];
            int b = CompactBoard.decodeBoard(m);
            int s = CompactBoard.decodeSquare(m);
            int priority = 0;
            if (board.isMetaWin(b, s, forX)) {
                priority = 100;
            } else if (board.isSubBoardWin(b, s, forX)) {
                priority = 50;
            } else if (board.isSubBoardWin(b, s, !forX)) {
                priority = 30;
            } else if (s == 0 || s == 2 || s == 6 || s == 8) {
                // Prefer corners over square 4, which grants the opponent a free move under house rules
                priority = 1;
            }
            if (priority > bestPriority || (priority == bestPriority && rng.nextBoolean())) {
                bestPriority = priority;
                bestMove = m;
            }
        }
        return toAiMove(bestMove);
    }

    private AiMove searchWithBudget(
            CompactBoard board,
            int[] rootMoves,
            int moveCount,
            int maxDepth,
            long timeBudgetNanos,
            boolean addVariety,
            Random rng) {
        SearchContext ctx = new SearchContext(System.nanoTime() + timeBudgetNanos, maxDepth);

        // Quick immediate win check before deep search
        boolean forX = board.xIsNext();
        for (int i = 0; i < moveCount; i++) {
            int m = rootMoves[i];
            int b = CompactBoard.decodeBoard(m);
            int s = CompactBoard.decodeSquare(m);
            if (board.isMetaWin(b, s, forX)) {
                return toAiMove(m);
            }
        }

        orderMoves(board, rootMoves, moveCount, -1);

        int bestMove = rootMoves[0];
        int[] scores = new int[moveCount];
        boolean haveCompletedDepth = false;

        for (int depth = 1; depth <= maxDepth; depth++) {
            if (ctx.isTimedOut()) {
                break;
            }

            int[] iterScores = new int[moveCount];
            int alpha = -INF;
            int beta = INF;
            int iterBestMove = rootMoves[0];
            int iterBestScore = -INF;
            boolean completed = true;

            for (int i = 0; i < moveCount; i++) {
                int m = rootMoves[i];
                int b = CompactBoard.decodeBoard(m);
                int s = CompactBoard.decodeSquare(m);
                // When adding variety, keep the search lower bound below (iterBestScore - MEDIUM_VARIETY_MARGIN)
                // so any move within the variety band gets an exact score, while clearly worse moves fail low
                // with a guaranteed upper bound strictly below the variety threshold.
                int searchAlpha = addVariety
                        ? (iterBestScore == -INF ? -INF : Math.max(-INF, iterBestScore - MEDIUM_VARIETY_MARGIN - 1))
                        : alpha;
                int undo = board.applyMove(b, s);
                int score = -negamax(board, depth - 1, -beta, -searchAlpha, 1, ctx);
                board.undoMove(b, s, undo);

                if (ctx.aborted) {
                    completed = false;
                    break;
                }

                iterScores[i] = score;
                if (score > iterBestScore) {
                    iterBestScore = score;
                    iterBestMove = m;
                }
                if (score > alpha) {
                    alpha = score;
                }
            }

            if (completed) {
                haveCompletedDepth = true;
                bestMove = iterBestMove;
                System.arraycopy(iterScores, 0, scores, 0, moveCount);

                // Promote best move to front for next iteration
                for (int i = 1; i < moveCount; i++) {
                    if (rootMoves[i] == bestMove) {
                        int tmpMove = rootMoves[0];
                        rootMoves[0] = rootMoves[i];
                        rootMoves[i] = tmpMove;
                        int tmpScore = scores[0];
                        scores[0] = scores[i];
                        scores[i] = tmpScore;
                        break;
                    }
                }

                // Forced mate found
                if (iterBestScore >= UtttEvaluator.WIN_SCORE - 100) {
                    break;
                }
            }
        }

        if (addVariety && haveCompletedDepth && scores[0] < MATE_THRESHOLD) {
            int bestScore = scores[0];
            int threshold = bestScore - MEDIUM_VARIETY_MARGIN;
            int candidateCount = 0;
            for (int i = 0; i < moveCount; i++) {
                if (scores[i] >= threshold) {
                    candidateCount++;
                }
            }
            if (candidateCount > 1) {
                int pick = rng.nextInt(candidateCount);
                for (int i = 0; i < moveCount; i++) {
                    if (scores[i] >= threshold) {
                        if (pick == 0) {
                            return toAiMove(rootMoves[i]);
                        }
                        pick--;
                    }
                }
            }
        }

        return toAiMove(bestMove);
    }

    private int negamax(CompactBoard board, int depth, int alpha, int beta, int ply, SearchContext ctx) {
        if ((++ctx.nodes & 2047) == 0 && ctx.isTimedOut()) {
            ctx.aborted = true;
            return 0;
        }

        GameResult outcome = board.getOutcome();
        if (outcome != null) {
            if (outcome == GameResult.DRAW) {
                return 0;
            }
            boolean xWon = outcome == GameResult.X_WIN;
            boolean sideToMoveWon = (xWon == board.xIsNext());
            return sideToMoveWon ? (UtttEvaluator.WIN_SCORE - ply) : -(UtttEvaluator.WIN_SCORE - ply);
        }

        if (depth <= 0) {
            return UtttEvaluator.evaluate(board);
        }

        int alphaOrig = alpha;
        long key = board.hash();
        int ttIdx = (int) (key & TT_MASK);
        int ttBestMove = -1;

        if (ctx.ttUsed[ttIdx] && ctx.ttKey[ttIdx] == key) {
            ttBestMove = ctx.ttMove[ttIdx];
            if (ctx.ttDepth[ttIdx] >= depth) {
                int ttScore = fromTtScore(ctx.ttScore[ttIdx], ply);
                byte flag = ctx.ttFlag[ttIdx];
                if (flag == TT_EXACT) {
                    return ttScore;
                } else if (flag == TT_LOWER && ttScore > alpha) {
                    alpha = ttScore;
                } else if (flag == TT_UPPER && ttScore < beta) {
                    beta = ttScore;
                }
                if (alpha >= beta) {
                    return ttScore;
                }
            }
        }

        int[] moves = ctx.moveBuffers[ply];
        int moveCount = board.generateLegalMoves(moves);
        if (moveCount == 0) {
            return 0;
        }

        orderMoves(board, moves, moveCount, ttBestMove);

        int bestScore = -INF;
        int bestMove = moves[0];

        for (int i = 0; i < moveCount; i++) {
            int m = moves[i];
            int b = CompactBoard.decodeBoard(m);
            int s = CompactBoard.decodeSquare(m);
            int undo = board.applyMove(b, s);
            int score = -negamax(board, depth - 1, -beta, -alpha, ply + 1, ctx);
            board.undoMove(b, s, undo);

            if (ctx.aborted) {
                return 0;
            }

            if (score > bestScore) {
                bestScore = score;
                bestMove = m;
            }
            if (score > alpha) {
                alpha = score;
            }
            if (alpha >= beta) {
                break;
            }
        }

        byte flag;
        if (bestScore <= alphaOrig) {
            flag = TT_UPPER;
        } else if (bestScore >= beta) {
            flag = TT_LOWER;
        } else {
            flag = TT_EXACT;
        }

        ctx.ttUsed[ttIdx] = true;
        ctx.ttKey[ttIdx] = key;
        ctx.ttScore[ttIdx] = toTtScore(bestScore, ply);
        ctx.ttDepth[ttIdx] = (byte) depth;
        ctx.ttFlag[ttIdx] = flag;
        ctx.ttMove[ttIdx] = bestMove;

        return bestScore;
    }

    static int toTtScore(int score, int ply) {
        if (score >= MATE_THRESHOLD) {
            return score + ply;
        }
        if (score <= -MATE_THRESHOLD) {
            return score - ply;
        }
        return score;
    }

    static int fromTtScore(int ttScore, int ply) {
        if (ttScore >= MATE_THRESHOLD) {
            return ttScore - ply;
        }
        if (ttScore <= -MATE_THRESHOLD) {
            return ttScore + ply;
        }
        return ttScore;
    }

    private void orderMoves(CompactBoard board, int[] moves, int count, int ttBestMove) {
        if (count <= 1) {
            return;
        }
        boolean forX = board.xIsNext();
        int closed = board.bigClosed();
        int[] priorities = new int[count];

        for (int i = 0; i < count; i++) {
            int m = moves[i];
            if (m == ttBestMove) {
                priorities[i] = 1_000_000;
                continue;
            }
            int b = CompactBoard.decodeBoard(m);
            int s = CompactBoard.decodeSquare(m);
            int p = SQUARE_ORDER_BONUS[s];
            if (b == 4) {
                p += 3;
            }
            if (board.isMetaWin(b, s, forX)) {
                p += 500_000;
            } else if (board.isSubBoardWin(b, s, forX)) {
                p += 2_000;
            } else if (board.isSubBoardWin(b, s, !forX)) {
                p += 1_000;
            }
            // Avoid giving opponent a free move (square 4 or closed target board) when not winning a board
            if (p < 1_000 && (s == CompactBoard.FREE_BOARD || (closed & (1 << s)) != 0)) {
                p -= 20;
            }
            priorities[i] = p;
        }

        // Insertion sort (fast for small move lists, usually <= 9)
        for (int i = 1; i < count; i++) {
            int curMove = moves[i];
            int curPrio = priorities[i];
            int j = i - 1;
            while (j >= 0 && priorities[j] < curPrio) {
                moves[j + 1] = moves[j];
                priorities[j + 1] = priorities[j];
                j--;
            }
            moves[j + 1] = curMove;
            priorities[j + 1] = curPrio;
        }
    }

    private static AiMove toAiMove(int encoded) {
        return new AiMove(CompactBoard.decodeSquare(encoded), CompactBoard.decodeBoard(encoded));
    }

    private static final class SearchContext {
        final long deadlineNanos;
        final int[][] moveBuffers;
        final boolean[] ttUsed = new boolean[TT_SIZE];
        final long[] ttKey = new long[TT_SIZE];
        final int[] ttScore = new int[TT_SIZE];
        final byte[] ttDepth = new byte[TT_SIZE];
        final byte[] ttFlag = new byte[TT_SIZE];
        final int[] ttMove = new int[TT_SIZE];
        long nodes;
        boolean aborted;

        SearchContext(long deadlineNanos, int maxDepth) {
            this.deadlineNanos = deadlineNanos;
            this.moveBuffers = new int[maxDepth + 3][81];
        }

        boolean isTimedOut() {
            return System.nanoTime() >= deadlineNanos;
        }
    }
}
