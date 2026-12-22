import type { BoardState, PlayerRole, SquareValue } from '../types';

export interface LastMove {
  boardIndex: number;
  squareIndex: number;
  player: 'X' | 'O';
}

export function getLastOpponentMove(
  history: BoardState[],
  stepNumber: number,
  playerRole: PlayerRole
): LastMove | null {
  if (!playerRole || stepNumber <= 0 || stepNumber >= history.length) {
    return null;
  }

  const prev = history[stepNumber - 1];
  const curr = history[stepNumber];
  if (!prev?.squares || !curr?.squares) {
    return null;
  }

  let found: LastMove | null = null;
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
        if (before !== null || (after !== 'X' && after !== 'O') || found !== null) {
          return null;
        }
        found = { boardIndex, squareIndex, player: after };
      }
    }
  }

  if (!found || found.player === playerRole) {
    return null;
  }

  return found;
}

export function calculateMetaWinner(bigSquares: SquareValue[]): SquareValue {
  const lines = [
    [0, 1, 2],
    [3, 4, 5],
    [6, 7, 8],
    [0, 3, 6],
    [1, 4, 7],
    [2, 5, 8],
    [0, 4, 8],
    [2, 4, 6],
  ];
  for (const player of ['X', 'O'] as const) {
    const fixedSquares = bigSquares.slice();
    for (let k = 0; k < fixedSquares.length; k++) {
      if (fixedSquares[k] === '/') fixedSquares[k] = player;
    }
    for (const [a, b, c] of lines) {
      if (
        fixedSquares[a] &&
        fixedSquares[a] === fixedSquares[b] &&
        fixedSquares[a] === fixedSquares[c]
      ) {
        return fixedSquares[a];
      }
    }
  }
  return null;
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
