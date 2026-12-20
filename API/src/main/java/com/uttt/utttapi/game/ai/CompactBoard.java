package com.uttt.utttapi.game.ai;

import java.util.List;
import java.util.Random;

import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.room.GameResult;

/**
 * Lightweight bitmask-backed Ultimate Tic Tac Toe board matching the server's exact house rules:
 * <ul>
 *   <li>{@code availableBoard == 4} permits playing on any unfinished sub-board (including board 4).</li>
 *   <li>Winning a sub-board sets {@code availableBoard = 4} (free move for the next player).</li>
 *   <li>Tied sub-boards ({@code "/"}) act as wildcards for both X and O in meta-board win detection.</li>
 * </ul>
 */
public final class CompactBoard {

    public static final int FULL_MASK = 0x1FF;
    public static final int FREE_BOARD = 4;

    public static final int[] WIN_MASKS = {
        0b000000111, // 0,1,2
        0b000111000, // 3,4,5
        0b111000000, // 6,7,8
        0b001001001, // 0,3,6
        0b010010010, // 1,4,7
        0b100100100, // 2,5,8
        0b100010001, // 0,4,8
        0b001010100  // 2,4,6
    };

    private static final long[][] ZOBRIST_X = new long[9][9];
    private static final long[][] ZOBRIST_O = new long[9][9];
    private static final long[] ZOBRIST_BIG_X = new long[9];
    private static final long[] ZOBRIST_BIG_O = new long[9];
    private static final long[] ZOBRIST_BIG_DRAW = new long[9];
    private static final long[] ZOBRIST_AVAIL = new long[9];
    private static final long ZOBRIST_X_TURN;

    static {
        Random rng = new Random(0x5554_5454_4149L);
        for (int b = 0; b < 9; b++) {
            ZOBRIST_BIG_X[b] = rng.nextLong();
            ZOBRIST_BIG_O[b] = rng.nextLong();
            ZOBRIST_BIG_DRAW[b] = rng.nextLong();
            ZOBRIST_AVAIL[b] = rng.nextLong();
            for (int s = 0; s < 9; s++) {
                ZOBRIST_X[b][s] = rng.nextLong();
                ZOBRIST_O[b][s] = rng.nextLong();
            }
        }
        ZOBRIST_X_TURN = rng.nextLong();
    }

    final int[] xMask = new int[9];
    final int[] oMask = new int[9];
    int bigX;
    int bigO;
    int bigDraw;
    int availableBoard;
    boolean xIsNext;
    long hash;

    public CompactBoard() {
        this.availableBoard = FREE_BOARD;
        this.xIsNext = true;
        this.hash = computeHash();
    }

    public CompactBoard copy() {
        CompactBoard c = new CompactBoard();
        System.arraycopy(this.xMask, 0, c.xMask, 0, 9);
        System.arraycopy(this.oMask, 0, c.oMask, 0, 9);
        c.bigX = this.bigX;
        c.bigO = this.bigO;
        c.bigDraw = this.bigDraw;
        c.availableBoard = this.availableBoard;
        c.xIsNext = this.xIsNext;
        c.hash = this.hash;
        return c;
    }

    public static CompactBoard fromBoardState(BoardState state) {
        CompactBoard board = new CompactBoard();
        List<List<String>> squares = state.getSquares();
        for (int b = 0; b < 9; b++) {
            int xm = 0;
            int om = 0;
            List<String> sub = squares.get(b);
            for (int s = 0; s < 9; s++) {
                String val = sub.get(s);
                if ("X".equals(val)) {
                    xm |= (1 << s);
                } else if ("O".equals(val)) {
                    om |= (1 << s);
                }
            }
            board.xMask[b] = xm;
            board.oMask[b] = om;
        }
        int bx = 0;
        int bo = 0;
        int bd = 0;
        List<String> bigSquares = state.getBigSquares();
        for (int b = 0; b < 9; b++) {
            String val = bigSquares.get(b);
            if ("X".equals(val)) {
                bx |= (1 << b);
            } else if ("O".equals(val)) {
                bo |= (1 << b);
            } else if ("/".equals(val)) {
                bd |= (1 << b);
            }
        }
        board.bigX = bx;
        board.bigO = bo;
        board.bigDraw = bd;
        board.availableBoard = state.getAvailableBoard();
        board.xIsNext = Boolean.TRUE.equals(state.getXIsNext());
        board.hash = board.computeHash();
        return board;
    }

    private long computeHash() {
        long h = ZOBRIST_AVAIL[availableBoard];
        if (xIsNext) {
            h ^= ZOBRIST_X_TURN;
        }
        for (int b = 0; b < 9; b++) {
            int bit = 1 << b;
            if ((bigX & bit) != 0) {
                h ^= ZOBRIST_BIG_X[b];
            } else if ((bigO & bit) != 0) {
                h ^= ZOBRIST_BIG_O[b];
            } else if ((bigDraw & bit) != 0) {
                h ^= ZOBRIST_BIG_DRAW[b];
            }
            int xm = xMask[b];
            int om = oMask[b];
            for (int s = 0; s < 9; s++) {
                int sBit = 1 << s;
                if ((xm & sBit) != 0) {
                    h ^= ZOBRIST_X[b][s];
                } else if ((om & sBit) != 0) {
                    h ^= ZOBRIST_O[b][s];
                }
            }
        }
        return h;
    }

    public static boolean hasWin(int mask) {
        for (int win : WIN_MASKS) {
            if ((mask & win) == win) {
                return true;
            }
        }
        return false;
    }

    public int bigClosed() {
        return bigX | bigO | bigDraw;
    }

    public boolean xIsNext() {
        return xIsNext;
    }

    public int availableBoard() {
        return availableBoard;
    }

    public long hash() {
        return hash;
    }

    /**
     * Checks meta-board outcome. Checks X before O to match {@code UltimateTicTacToe} and {@code GameOutcomeResolver}.
     */
    public GameResult getOutcome() {
        if (hasWin(bigX | bigDraw)) {
            return GameResult.X_WIN;
        }
        if (hasWin(bigO | bigDraw)) {
            return GameResult.O_WIN;
        }
        if (bigClosed() == FULL_MASK) {
            return GameResult.DRAW;
        }
        return null;
    }

    /**
     * Encodes legal moves into {@code out} as {@code (boardIndex << 4) | squareIndex}.
     * Returns the number of legal moves written. {@code out} must have length >= 81.
     */
    public int generateLegalMoves(int[] out) {
        if (getOutcome() != null) {
            return 0;
        }
        int count = 0;
        int closed = bigClosed();
        if (availableBoard == FREE_BOARD) {
            for (int b = 0; b < 9; b++) {
                if ((closed & (1 << b)) != 0) {
                    continue;
                }
                int empty = ~(xMask[b] | oMask[b]) & FULL_MASK;
                while (empty != 0) {
                    int s = Integer.numberOfTrailingZeros(empty);
                    out[count++] = (b << 4) | s;
                    empty &= empty - 1;
                }
            }
        } else {
            int b = availableBoard;
            if ((closed & (1 << b)) == 0) {
                int empty = ~(xMask[b] | oMask[b]) & FULL_MASK;
                while (empty != 0) {
                    int s = Integer.numberOfTrailingZeros(empty);
                    out[count++] = (b << 4) | s;
                    empty &= empty - 1;
                }
            }
        }
        return count;
    }

    public static int decodeBoard(int encoded) {
        return encoded >>> 4;
    }

    public static int decodeSquare(int encoded) {
        return encoded & 0x0F;
    }

    public static int encodeMove(int boardIndex, int squareIndex) {
        return (boardIndex << 4) | squareIndex;
    }

    /**
     * Reversible move application returning a compact undo token.
     * Caller must pass the exact token to {@link #undoMove(int, int, int)}.
     */
    public int applyMove(int boardIndex, int squareIndex) {
        int prevAvail = availableBoard;
        int bigChange = 0; // 0 = none, 1 = bigX, 2 = bigO, 3 = bigDraw

        int bBit = 1 << boardIndex;
        int sBit = 1 << squareIndex;
        int nextAvail = squareIndex;

        hash ^= ZOBRIST_AVAIL[prevAvail];
        hash ^= ZOBRIST_X_TURN;

        if (xIsNext) {
            xMask[boardIndex] |= sBit;
            hash ^= ZOBRIST_X[boardIndex][squareIndex];
            if (hasWin(xMask[boardIndex])) {
                bigX |= bBit;
                hash ^= ZOBRIST_BIG_X[boardIndex];
                bigChange = 1;
                nextAvail = FREE_BOARD;
            } else if ((xMask[boardIndex] | oMask[boardIndex]) == FULL_MASK) {
                bigDraw |= bBit;
                hash ^= ZOBRIST_BIG_DRAW[boardIndex];
                bigChange = 3;
            }
        } else {
            oMask[boardIndex] |= sBit;
            hash ^= ZOBRIST_O[boardIndex][squareIndex];
            if (hasWin(oMask[boardIndex])) {
                bigO |= bBit;
                hash ^= ZOBRIST_BIG_O[boardIndex];
                bigChange = 2;
                nextAvail = FREE_BOARD;
            } else if ((xMask[boardIndex] | oMask[boardIndex]) == FULL_MASK) {
                bigDraw |= bBit;
                hash ^= ZOBRIST_BIG_DRAW[boardIndex];
                bigChange = 3;
            }
        }

        if ((bigClosed() & (1 << squareIndex)) != 0) {
            nextAvail = FREE_BOARD;
        }

        availableBoard = nextAvail;
        hash ^= ZOBRIST_AVAIL[nextAvail];
        xIsNext = !xIsNext;

        return (prevAvail << 2) | bigChange;
    }

    public void undoMove(int boardIndex, int squareIndex, int undoToken) {
        int prevAvail = undoToken >>> 2;
        int bigChange = undoToken & 0x03;
        int bBit = 1 << boardIndex;
        int sBit = 1 << squareIndex;

        hash ^= ZOBRIST_AVAIL[availableBoard];
        hash ^= ZOBRIST_X_TURN;
        xIsNext = !xIsNext;

        if (bigChange == 1) {
            bigX &= ~bBit;
            hash ^= ZOBRIST_BIG_X[boardIndex];
        } else if (bigChange == 2) {
            bigO &= ~bBit;
            hash ^= ZOBRIST_BIG_O[boardIndex];
        } else if (bigChange == 3) {
            bigDraw &= ~bBit;
            hash ^= ZOBRIST_BIG_DRAW[boardIndex];
        }

        if (xIsNext) {
            xMask[boardIndex] &= ~sBit;
            hash ^= ZOBRIST_X[boardIndex][squareIndex];
        } else {
            oMask[boardIndex] &= ~sBit;
            hash ^= ZOBRIST_O[boardIndex][squareIndex];
        }

        availableBoard = prevAvail;
        hash ^= ZOBRIST_AVAIL[prevAvail];
    }

    /**
     * Returns whether playing (boardIndex, squareIndex) wins the sub-board immediately.
     */
    public boolean isSubBoardWin(int boardIndex, int squareIndex, boolean forX) {
        int sBit = 1 << squareIndex;
        int mask = (forX ? xMask[boardIndex] : oMask[boardIndex]) | sBit;
        return hasWin(mask);
    }

    /**
     * Returns whether playing (boardIndex, squareIndex) wins the meta-board immediately.
     */
    public boolean isMetaWin(int boardIndex, int squareIndex, boolean forX) {
        if (!isSubBoardWin(boardIndex, squareIndex, forX)) {
            return false;
        }
        int big = (forX ? bigX : bigO) | bigDraw | (1 << boardIndex);
        return hasWin(big);
    }
}
