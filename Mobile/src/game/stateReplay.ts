import { createInitialBoardState } from './initialGameState';
import type { BoardState, MoveTuple, SquareValue, State } from '../types';

const FREE_BOARD = 4;

const WIN_LINES: readonly [number, number, number][] = [
  [0, 1, 2],
  [3, 4, 5],
  [6, 7, 8],
  [0, 3, 6],
  [1, 4, 7],
  [2, 5, 8],
  [0, 4, 8],
  [2, 4, 6],
];

export interface ReplayCache {
  initialKey: string | null;
  moves: MoveTuple[];
  history: BoardState[];
}

function hasSubBoardWin(board: SquareValue[], mark: 'X' | 'O'): boolean {
  for (const [a, b, c] of WIN_LINES) {
    if (board[a] === mark && board[b] === mark && board[c] === mark) {
      return true;
    }
  }
  return false;
}

function isSubBoardFull(board: SquareValue[]): boolean {
  for (let i = 0; i < 9; i++) {
    if (board[i] !== 'X' && board[i] !== 'O') {
      return false;
    }
  }
  return true;
}

/**
 * Applies a single server-validated move `[squareIndex, boardIndex]` to a `BoardState`,
 * matching the canonical house rules in `CompactBoard.java`:
 * - `availableBoard === 4` permits playing on any unfinished sub-board.
 * - Winning a sub-board sets `availableBoard = 4` (free move for the next player).
 * - Tying a sub-board marks `"/"` on `bigSquares`.
 * - Routing to a closed sub-board (`bigSquares[squareIndex] != null`) sets `availableBoard = 4`.
 */
export function applyMoveToBoard(
  prev: BoardState,
  squareIndex: number,
  boardIndex: number
): BoardState {
  if (boardIndex < 0 || boardIndex > 8 || squareIndex < 0 || squareIndex > 8) {
    throw new Error(
      `Invalid move indices: square=${squareIndex}, board=${boardIndex}`
    );
  }

  const mark: 'X' | 'O' = prev.xIsNext ? 'X' : 'O';
  const nextSquares = prev.squares.slice();
  const nextSub = prev.squares[boardIndex].slice();
  nextSub[squareIndex] = mark;
  nextSquares[boardIndex] = nextSub;

  const nextBigSquares = prev.bigSquares.slice();
  let nextAvail = squareIndex;

  if (hasSubBoardWin(nextSub, mark)) {
    nextBigSquares[boardIndex] = mark;
    nextAvail = FREE_BOARD;
  } else if (isSubBoardFull(nextSub)) {
    nextBigSquares[boardIndex] = '/';
  }

  if (
    nextBigSquares[squareIndex] !== null &&
    nextBigSquares[squareIndex] !== undefined
  ) {
    nextAvail = FREE_BOARD;
  }

  return {
    squares: nextSquares,
    bigSquares: nextBigSquares,
    availableBoard: nextAvail,
    xIsNext: !prev.xIsNext,
  };
}

function movesSharePrefix(
  prevMoves: MoveTuple[],
  nextMoves: MoveTuple[]
): boolean {
  if (nextMoves.length < prevMoves.length) {
    return false;
  }
  for (let i = 0; i < prevMoves.length; i++) {
    if (
      prevMoves[i][0] !== nextMoves[i][0] ||
      prevMoves[i][1] !== nextMoves[i][1]
    ) {
      return false;
    }
  }
  return true;
}

/**
 * Reconstructs `BoardState[]` history from either a compact v2 move-log payload
 * (`{ v: 2, initial?, moves }`) or a legacy v1 payload (`{ history }`).
 * Reuses cached prefix snapshots when moves append incrementally.
 */
export function materializeStateHistory(
  state: State | null | undefined,
  prevCache?: ReplayCache | null
): { history: BoardState[]; cache: ReplayCache | null } | null {
  if (!state) {
    return null;
  }

  if (state.v === 2 || Array.isArray(state.moves)) {
    const moves = Array.isArray(state.moves) ? state.moves : [];
    const initialKey = state.initial ? JSON.stringify(state.initial) : null;

    if (
      prevCache &&
      prevCache.initialKey === initialKey &&
      prevCache.history.length === prevCache.moves.length + 1 &&
      movesSharePrefix(prevCache.moves, moves)
    ) {
      if (moves.length === prevCache.moves.length) {
        return { history: prevCache.history.slice(), cache: prevCache };
      }
      const nextHistory = prevCache.history.slice();
      let curr = nextHistory[nextHistory.length - 1];
      for (let i = prevCache.moves.length; i < moves.length; i++) {
        const [squareIndex, boardIndex] = moves[i];
        curr = applyMoveToBoard(curr, squareIndex, boardIndex);
        nextHistory.push(curr);
      }
      const nextMoves = moves.map(([s, b]): MoveTuple => [s, b]);
      return {
        history: nextHistory,
        cache: { initialKey, moves: nextMoves, history: nextHistory },
      };
    }

    const startBoard = state.initial ?? createInitialBoardState();
    const history: BoardState[] = [startBoard];
    let curr = startBoard;
    for (let i = 0; i < moves.length; i++) {
      const [squareIndex, boardIndex] = moves[i];
      curr = applyMoveToBoard(curr, squareIndex, boardIndex);
      history.push(curr);
    }
    const nextMoves = moves.map(([s, b]): MoveTuple => [s, b]);
    return {
      history,
      cache: { initialKey, moves: nextMoves, history },
    };
  }

  if (Array.isArray(state.history) && state.history.length > 0) {
    return { history: state.history, cache: null };
  }

  return null;
}
