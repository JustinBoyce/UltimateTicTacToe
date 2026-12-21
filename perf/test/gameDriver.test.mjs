import test from 'node:test';
import assert from 'node:assert/strict';
import {
  applyMoveToBoard,
  calculateWinner,
  createInitialBoardState,
  getHistoryLength,
  getLatestBoard,
  getLegalMoves,
  isGameTerminal,
  materializeHistory,
  pickNextMove,
} from '../src/gameDriver.mjs';

function makeEmptyBoard(availableBoard = 4, xIsNext = true) {
  return {
    squares: Array.from({ length: 9 }, () => Array(9).fill(null)),
    bigSquares: Array(9).fill(null),
    availableBoard,
    xIsNext,
  };
}

test('getLegalMoves returns all 81 squares when availableBoard is 4 on empty board', () => {
  const moves = getLegalMoves(makeEmptyBoard(4));
  assert.equal(moves.length, 81);
});

test('getLegalMoves restricts moves to specific availableBoard', () => {
  const board = makeEmptyBoard(2);
  board.squares[2][0] = 'X';
  const moves = getLegalMoves(board);
  assert.equal(moves.length, 8);
  assert.ok(moves.every((m) => m.j === 2 && m.i !== 0));
});

test('calculateWinner treats tied sub-boards ("/") as wildcards for both players', () => {
  assert.equal(calculateWinner(['X', '/', 'X', null, null, null, null, null, null]), 'X');
  assert.equal(calculateWinner(['/', 'O', 'O', null, null, null, null, null, null]), 'O');
});

test('isGameTerminal detects meta wins and returns no legal moves', () => {
  const board = makeEmptyBoard(4);
  board.bigSquares = ['X', 'X', 'X', null, null, null, null, null, null];
  assert.equal(isGameTerminal(board), true);
  assert.deepEqual(getLegalMoves(board), []);
});

test('pickNextMove with avoidEarlyWins avoids completing a sub-board when alternatives exist', () => {
  const board = makeEmptyBoard(0, true);
  board.squares[0][0] = 'X';
  board.squares[0][1] = 'X';
  // Square 2 would immediately win sub-board 0 for X
  for (let seed = 0; seed < 20; seed += 1) {
    const move = pickNextMove(board, { avoidEarlyWins: true, seed });
    assert.ok(move !== null);
    assert.equal(move.j, 0);
    assert.notEqual(move.i, 2);
  }
});

test('materializeHistory and getLatestBoard decode compact v2 move-log payloads', () => {
  const v2State = {
    v: 2,
    moves: [
      [0, 4], // X plays sq 0 on board 4 -> next board 0
      [1, 0], // O plays sq 1 on board 0 -> next board 1
      [4, 1], // X plays sq 4 on board 1 -> next board 4
    ],
  };

  assert.equal(getHistoryLength(v2State), 4);
  const history = materializeHistory(v2State);
  assert.equal(history.length, 4);

  const latest = getLatestBoard(v2State);
  assert.equal(latest.squares[4][0], 'X');
  assert.equal(latest.squares[0][1], 'O');
  assert.equal(latest.squares[1][4], 'X');
  assert.equal(latest.availableBoard, 4);
  assert.equal(latest.xIsNext, false);
});

test('applyMoveToBoard enforces sub-board win free-move, tie slash, and closed-target free-move rules', () => {
  // Sub-board win grants availableBoard = 4
  const preWin = createInitialBoardState();
  preWin.squares[0][0] = 'X';
  preWin.squares[0][1] = 'X';
  preWin.availableBoard = 0;
  preWin.xIsNext = true;

  const afterWin = applyMoveToBoard(preWin, 2, 0);
  assert.equal(afterWin.bigSquares[0], 'X');
  assert.equal(afterWin.availableBoard, 4);
  assert.equal(afterWin.xIsNext, false);

  // Sub-board tie marks "/" and keeps squareIndex if target board is open
  const preTie = createInitialBoardState();
  preTie.squares[0] = ['X', 'X', 'O', 'O', 'O', 'X', 'X', 'O', null];
  preTie.availableBoard = 0;
  preTie.xIsNext = true;

  const afterTie = applyMoveToBoard(preTie, 8, 0);
  assert.equal(afterTie.bigSquares[0], '/');
  assert.equal(afterTie.availableBoard, 8);

  // Routing to an already closed sub-board grants availableBoard = 4
  const afterClosedRoute = applyMoveToBoard(afterTie, 0, 8);
  assert.equal(afterClosedRoute.squares[8][0], 'O');
  assert.equal(afterClosedRoute.availableBoard, 4);
});

test('getHistoryLength and getLatestBoard remain compatible with legacy v1 history payloads', () => {
  const b0 = createInitialBoardState();
  const b1 = applyMoveToBoard(b0, 0, 4);
  const legacyState = { history: [b0, b1] };

  assert.equal(getHistoryLength(legacyState), 2);
  assert.deepEqual(getLatestBoard(legacyState), b1);
});
