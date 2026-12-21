const FREE_BOARD = 4;

const WIN_LINES = [
  [0, 1, 2],
  [3, 4, 5],
  [6, 7, 8],
  [0, 3, 6],
  [1, 4, 7],
  [2, 5, 8],
  [0, 4, 8],
  [2, 4, 6],
];

export function createInitialBoardState() {
  return {
    squares: Array.from({ length: 9 }, () => Array(9).fill(null)),
    bigSquares: Array(9).fill(null),
    availableBoard: FREE_BOARD,
    xIsNext: true,
  };
}

function hasSubBoardWin(board, mark) {
  for (const [a, b, c] of WIN_LINES) {
    if (board[a] === mark && board[b] === mark && board[c] === mark) {
      return true;
    }
  }
  return false;
}

function isSubBoardFull(board) {
  for (let i = 0; i < 9; i += 1) {
    if (board[i] !== 'X' && board[i] !== 'O') {
      return false;
    }
  }
  return true;
}

export function applyMoveToBoard(prev, squareIndex, boardIndex) {
  if (boardIndex < 0 || boardIndex > 8 || squareIndex < 0 || squareIndex > 8) {
    throw new Error(`Invalid move indices: square=${squareIndex}, board=${boardIndex}`);
  }

  const mark = prev.xIsNext ? 'X' : 'O';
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

  if (nextBigSquares[squareIndex] !== null && nextBigSquares[squareIndex] !== undefined) {
    nextAvail = FREE_BOARD;
  }

  return {
    squares: nextSquares,
    bigSquares: nextBigSquares,
    availableBoard: nextAvail,
    xIsNext: !prev.xIsNext,
  };
}

export function calculateWinner(squares) {
  for (const player of ['X', 'O']) {
    const normalized = squares.map((cell) => (cell === '/' ? player : cell));
    for (const [a, b, c] of WIN_LINES) {
      if (normalized[a] && normalized[a] === normalized[b] && normalized[b] === normalized[c]) {
        return normalized[a];
      }
    }
  }
  return null;
}

export function isGameTerminal(boardState) {
  if (!boardState || !Array.isArray(boardState.bigSquares)) return true;
  if (calculateWinner(boardState.bigSquares) !== null) return true;
  return boardState.bigSquares.every((cell) => cell !== null && cell !== undefined);
}

export function getHistoryLength(state) {
  if (!state) return 0;
  if (state.v === 2 || Array.isArray(state.moves)) {
    return (Array.isArray(state.moves) ? state.moves.length : 0) + 1;
  }
  if (Array.isArray(state.history)) {
    return state.history.length;
  }
  return 0;
}

export function materializeHistory(state) {
  if (!state) return [];
  if (state.v === 2 || Array.isArray(state.moves)) {
    const moves = Array.isArray(state.moves) ? state.moves : [];
    const startBoard = state.initial ?? createInitialBoardState();
    const history = [startBoard];
    let curr = startBoard;
    for (const [squareIndex, boardIndex] of moves) {
      curr = applyMoveToBoard(curr, squareIndex, boardIndex);
      history.push(curr);
    }
    return history;
  }
  if (Array.isArray(state.history)) {
    return state.history;
  }
  return [];
}

export function getLatestBoard(state) {
  const history = materializeHistory(state);
  if (history.length === 0) {
    return null;
  }
  return history[history.length - 1];
}

/**
 * Returns all legal moves as { i: squareIndex, j: boardIndex } matching UltimateTicTacToe.java.
 * Note: availableBoard === 4 means any non-closed sub-board is playable.
 */
export function getLegalMoves(boardState) {
  if (!boardState || isGameTerminal(boardState)) {
    return [];
  }

  const { squares, bigSquares, availableBoard } = boardState;
  const candidateBoards =
    availableBoard === 4
      ? [0, 1, 2, 3, 4, 5, 6, 7, 8]
      : [availableBoard];

  const moves = [];
  for (const boardIndex of candidateBoards) {
    if (boardIndex < 0 || boardIndex > 8) continue;
    if (bigSquares[boardIndex] !== null && bigSquares[boardIndex] !== undefined) continue;
    const subBoard = squares[boardIndex];
    if (!Array.isArray(subBoard)) continue;
    for (let squareIndex = 0; squareIndex < 9; squareIndex += 1) {
      if (subBoard[squareIndex] === null || subBoard[squareIndex] === undefined) {
        moves.push({ i: squareIndex, j: boardIndex });
      }
    }
  }
  return moves;
}

function wouldWinSubBoard(subBoard, squareIndex, mark) {
  const copy = subBoard.slice();
  copy[squareIndex] = mark;
  return calculateWinner(copy) === mark;
}

/**
 * Picks a legal move. When avoidEarlyWins is true (used in deep-game payload tests),
 * prefers moves that keep the game alive longer so state.history grows cleanly.
 */
export function pickNextMove(boardState, { avoidEarlyWins = false, seed = 0 } = {}) {
  const moves = getLegalMoves(boardState);
  if (moves.length === 0) return null;

  if (avoidEarlyWins) {
    const mark = boardState.xIsNext ? 'X' : 'O';
    const nonWinning = moves.filter(
      (move) => !wouldWinSubBoard(boardState.squares[move.j], move.i, mark)
    );
    if (nonWinning.length > 0) {
      return nonWinning[Math.abs(seed) % nonWinning.length];
    }
  }

  return moves[Math.abs(seed) % moves.length];
}
