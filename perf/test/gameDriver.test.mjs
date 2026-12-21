import test from 'node:test';
import assert from 'node:assert/strict';
import {
  calculateWinner,
  getLegalMoves,
  isGameTerminal,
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
