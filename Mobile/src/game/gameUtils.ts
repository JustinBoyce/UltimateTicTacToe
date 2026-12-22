import type { BoardState, PlayerRole, SquareValue } from '../types';

export interface MoveDiff {
  boardIndex: number;
  squareIndex: number;
  player: 'X' | 'O';
}

export const POSITION_LABELS = [
  'Top-Left',
  'Top',
  'Top-Right',
  'Left',
  'Center',
  'Right',
  'Bottom-Left',
  'Bottom',
  'Bottom-Right',
] as const;

export const META_WIN_LINES: readonly [number, number, number][] = [
  [0, 1, 2],
  [3, 4, 5],
  [6, 7, 8],
  [0, 3, 6],
  [1, 4, 7],
  [2, 5, 8],
  [0, 4, 8],
  [2, 4, 6],
];

export function getMoveDiffAtStep(
  history: BoardState[],
  stepNumber: number
): MoveDiff | null {
  if (stepNumber <= 0 || stepNumber >= history.length) {
    return null;
  }

  const prev = history[stepNumber - 1];
  const curr = history[stepNumber];
  if (!prev?.squares || !curr?.squares) {
    return null;
  }

  let found: MoveDiff | null = null;
  for (let boardIndex = 0; boardIndex < curr.squares.length; boardIndex++) {
    const prevBoard = prev.squares[boardIndex];
    const currBoard = curr.squares[boardIndex];
    if (!prevBoard || !currBoard || prevBoard.length !== currBoard.length) {
      return null;
    }

    for (let squareIndex = 0; squareIndex < currBoard.length; squareIndex++) {
      const before = prevBoard[squareIndex];
      const after = currBoard[squareIndex];
      if (before !== after) {
        if (
          before !== null ||
          (after !== 'X' && after !== 'O') ||
          found !== null
        ) {
          return null;
        }
        found = { boardIndex, squareIndex, player: after };
      }
    }
  }

  return found;
}

export function getLastOpponentMove(
  history: BoardState[],
  stepNumber: number,
  playerRole: PlayerRole
): MoveDiff | null {
  if (!playerRole) {
    return null;
  }
  const found = getMoveDiffAtStep(history, stepNumber);
  if (!found || found.player === playerRole) {
    return null;
  }
  return found;
}

export function getMetaWinningLine(
  bigSquares: SquareValue[]
): { winner: 'X' | 'O'; line: readonly [number, number, number] } | null {
  for (const player of ['X', 'O'] as const) {
    const fixedSquares = bigSquares.slice();
    for (let k = 0; k < fixedSquares.length; k++) {
      if (fixedSquares[k] === '/') {
        fixedSquares[k] = player;
      }
    }
    for (const line of META_WIN_LINES) {
      const [a, b, c] = line;
      if (
        fixedSquares[a] &&
        fixedSquares[a] === fixedSquares[b] &&
        fixedSquares[a] === fixedSquares[c]
      ) {
        return { winner: player, line };
      }
    }
  }
  return null;
}

export function calculateMetaWinner(bigSquares: SquareValue[]): SquareValue {
  return getMetaWinningLine(bigSquares)?.winner ?? null;
}

export function isMetaDraw(bigSquares: SquareValue[]): boolean {
  if (calculateMetaWinner(bigSquares) !== null) return false;
  return bigSquares.every((c) => c !== null && c !== undefined);
}

export function isGameTerminal(board: BoardState): boolean {
  return (
    calculateMetaWinner(board.bigSquares) !== null ||
    isMetaDraw(board.bigSquares)
  );
}

export function formatMoveSummary(diff: MoveDiff | null, step: number): string {
  if (step === 0) {
    return 'Game start';
  }
  if (!diff) {
    return `Move #${step}`;
  }
  const boardName = POSITION_LABELS[diff.boardIndex] ?? `Board ${diff.boardIndex + 1}`;
  const squareName = POSITION_LABELS[diff.squareIndex] ?? `Cell ${diff.squareIndex + 1}`;
  return `${diff.player} · ${boardName} → ${squareName}`;
}
