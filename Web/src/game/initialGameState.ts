import type { BoardState } from '../types';

export function createInitialBoardState(): BoardState {
  return {
    squares: Array.from({ length: 9 }, () => Array(9).fill(null)),
    bigSquares: Array(9).fill(null),
    availableBoard: 4,
    xIsNext: true,
  };
}

export function createInitialGameHistory(): BoardState[] {
  return [createInitialBoardState()];
}
