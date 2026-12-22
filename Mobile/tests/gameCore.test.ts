import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import { createInitialBoardState } from '../src/game/initialGameState';
import {
  applyMoveToBoard,
  materializeStateHistory,
} from '../src/game/stateReplay';
import {
  calculateMetaWinner,
  formatMoveSummary,
  getLastOpponentMove,
  getMetaWinningLine,
  isGameTerminal,
  isMetaDraw,
} from '../src/game/gameUtils';
import {
  formatRoomIdForDisplay,
  isValidRoomId,
  normalizeRoomId,
} from '../src/utils/roomId';

describe('roomId utilities', () => {
  it('normalizes whitespace, lowercase, and punctuation', () => {
    assert.equal(normalizeRoomId(' ab-c123 '), 'ABC123');
    assert.equal(isValidRoomId('abc123'), true);
    assert.equal(isValidRoomId('AB12'), false);
    assert.equal(isValidRoomId('ABC1234'), false);
    assert.equal(formatRoomIdForDisplay('abc123'), 'ABC 123');
  });
});

describe('stateReplay & CompactBoard parity', () => {
  it('routes next player to the board matching the played square index', () => {
    const init = createInitialBoardState();
    const afterX = applyMoveToBoard(init, 2, 0);
    assert.equal(afterX.squares[0][2], 'X');
    assert.equal(afterX.availableBoard, 2);
    assert.equal(afterX.xIsNext, false);
  });

  it('grants a free move (availableBoard === 4) when winning a sub-board', () => {
    let state = createInitialBoardState();
    state = applyMoveToBoard(state, 0, 0);
    state = applyMoveToBoard(state, 0, 1);
    state = applyMoveToBoard(state, 1, 0);
    state = applyMoveToBoard(state, 1, 1);
    state = applyMoveToBoard(state, 2, 0);
    assert.equal(state.bigSquares[0], 'X');
    assert.equal(state.availableBoard, 4);
  });

  it('grants a free move when routed to an already-won sub-board', () => {
    const board = createInitialBoardState();
    board.bigSquares[3] = 'X';
    const next = applyMoveToBoard(board, 3, 0);
    assert.equal(next.availableBoard, 4);
  });

  it('marks tied sub-boards with "/" and treats them as wildcards for both players', () => {
    const board = createInitialBoardState();
    board.squares[0] = ['X', 'O', 'X', 'X', 'O', 'O', 'O', 'X', null];
    board.xIsNext = true;
    const afterTie = applyMoveToBoard(board, 8, 0);
    assert.equal(afterTie.bigSquares[0], '/');

    const big: ('X' | 'O' | '/' | null)[] = [
      '/', 'O', 'O',
      null, null, null,
      null, null, null,
    ];
    assert.equal(calculateMetaWinner(big), 'O');
    assert.deepEqual(getMetaWinningLine(big), { winner: 'O', line: [0, 1, 2] });
    assert.equal(isMetaDraw(big), false);
  });

  it('replays compact v2 move logs incrementally with prefix caching', () => {
    const first = materializeStateHistory({
      v: 2,
      moves: [
        [0, 4],
        [3, 0],
      ],
    });
    if (!first) {
      assert.fail('Expected first replay result to be non-null');
    }
    assert.equal(first.history.length, 3);
    assert.equal(first.history[2].squares[0][3], 'O');

    const second = materializeStateHistory(
      {
        v: 2,
        moves: [
          [0, 4],
          [3, 0],
          [8, 3],
        ],
      },
      first.cache
    );
    if (!second) {
      assert.fail('Expected second replay result to be non-null');
    }
    assert.equal(second.history.length, 4);
    assert.equal(second.history[3].squares[3][8], 'X');
    assert.equal(second.history[3].availableBoard, 8);
  });
});

describe('gameUtils', () => {
  it('detects last opponent move only when the opponent made the step', () => {
    const replayed = materializeStateHistory({
      v: 2,
      moves: [
        [4, 0],
        [2, 4],
      ],
    });
    if (!replayed) {
      assert.fail('Expected replay result to be non-null');
    }

    assert.deepEqual(getLastOpponentMove(replayed.history, 2, 'X'), {
      boardIndex: 4,
      squareIndex: 2,
      player: 'O',
    });
    assert.equal(getLastOpponentMove(replayed.history, 2, 'O'), null);
    assert.equal(
      formatMoveSummary({ boardIndex: 4, squareIndex: 2, player: 'O' }, 2),
      'O · Center → Top-Right'
    );
  });

  it('detects terminal draw when all 9 sub-boards are filled without a winning line', () => {
    const drawBig: ('X' | 'O' | '/' | null)[] = [
      'X', 'O', 'X',
      'X', 'O', 'O',
      'O', 'X', 'X',
    ];
    assert.equal(calculateMetaWinner(drawBig), null);
    assert.equal(isMetaDraw(drawBig), true);
    const board = createInitialBoardState();
    board.bigSquares = drawBig;
    assert.equal(isGameTerminal(board), true);
  });
});
