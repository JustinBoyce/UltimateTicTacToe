import { createUserSession } from '../browser.mjs';
import {
  clickBoardSquare,
  createRoom,
  getHistoryCount,
  getStatusText,
  joinRoom,
  leaveRoomIfInRoom,
  playAnyLegalMove,
  sendChatMessage,
  waitForChatMessage,
  waitForGameStarted,
  waitForHistoryCount,
} from '../pageHelpers.mjs';

// Genuine 17-move PvP game where X wins boards 0, 1, 2 (top row) with zero collisions.
// Used when the dev-only Set Almost Won button is disabled (e.g. production builds).
const GENUINE_X_WIN_MOVES = [
  ['X', 0, 6],
  ['O', 6, 0],
  ['X', 0, 7],
  ['O', 7, 0],
  ['X', 0, 8],
  ['O', 8, 1],
  ['X', 1, 6],
  ['O', 6, 1],
  ['X', 1, 7],
  ['O', 7, 1],
  ['X', 1, 8],
  ['O', 8, 2],
  ['X', 2, 6],
  ['O', 6, 2],
  ['X', 2, 7],
  ['O', 7, 2],
  ['X', 2, 8],
];

function assert(condition, message) {
  if (!condition) {
    throw new Error(`Assertion failed: ${message}`);
  }
}

export async function runMultiUserPvpScenario(browser, config) {
  const startedAt = Date.now();
  const users = [];
  const checks = [];
  const timeoutMs = config.timeoutMs;

  let alice;
  let bob;
  let charlie;

  try {
    [alice, bob, charlie] = await Promise.all([
      createUserSession(browser, { label: 'alice-X', webUrl: config.webUrl, timeoutMs }),
      createUserSession(browser, { label: 'bob-O', webUrl: config.webUrl, timeoutMs }),
      createUserSession(browser, { label: 'charlie-3rd', webUrl: config.webUrl, timeoutMs }),
    ]);
    users.push(alice, bob, charlie);
    checks.push('3 browser users connected');

    // 1. Alice creates a PvP room
    const created = await createRoom(alice.page, timeoutMs);
    assert(created.roomId.length >= 4, `Expected valid room ID, got "${created.roomId}"`);
    assert(created.roleText.includes('X'), `Expected Alice role X, got "${created.roleText}"`);

    // 2. Bob joins using lowercase code (tests UI/server normalization)
    const joined = await joinRoom(bob.page, created.roomId.toLowerCase(), { timeoutMs });
    assert(joined.roleText.includes('O'), `Expected Bob role O, got "${joined.roleText}"`);
    await Promise.all([
      waitForGameStarted(alice.page, timeoutMs),
      waitForGameStarted(bob.page, timeoutMs),
    ]);
    checks.push(`room ${created.roomId} created & joined`);

    // 3. Charlie (3rd concurrent user) tests invalid room & full room rejection
    charlie.setAllowSocketErrors(true);
    const invalidRes = await joinRoom(charlie.page, 'ZZZZZZ', { expectError: true, timeoutMs });
    assert(invalidRes.errorText.length > 0, 'Expected error banner for non-existent room');
    await charlie.page.locator('.error-message').click();
    await charlie.page.locator('.error-message').waitFor({ state: 'hidden', timeout: timeoutMs });

    const fullRes = await joinRoom(charlie.page, created.roomId, { expectError: true, timeoutMs });
    assert(
      fullRes.errorText.toLowerCase().includes('failed to join'),
      `Expected full-room error message, got "${fullRes.errorText}"`
    );
    await charlie.page.locator('.error-message').click();
    await charlie.page.locator('.error-message').waitFor({ state: 'hidden', timeout: timeoutMs });
    assert(
      await charlie.page.locator('.room-manager').isVisible(),
      'Charlie should remain in lobby after failed join'
    );
    charlie.setAllowSocketErrors(false);
    checks.push('3rd user invalid/full room errors handled cleanly');

    // 4. Alice & Bob play alternating legal moves
    const targetMoves = config.moves;
    for (let m = 0; m < targetMoves; m += 1) {
      const mover = m % 2 === 0 ? alice : bob;
      const opponent = m % 2 === 0 ? bob : alice;
      const expectedRole = m % 2 === 0 ? 'X' : 'O';
      const moverStatus = await getStatusText(mover.page);
      assert(
        moverStatus.includes(`Next Player: ${expectedRole}`) && moverStatus.includes('(Your turn)'),
        `Move ${m + 1}: unexpected mover status "${moverStatus}"`
      );
      await playAnyLegalMove(mover.page, {
        seed: m * 5 + 1,
        opponentPage: opponent.page,
        timeoutMs,
      });
    }
    const historyAfterMoves = await getHistoryCount(alice.page);
    assert(
      historyAfterMoves === targetMoves + 1,
      `Expected history count ${targetMoves + 1}, got ${historyAfterMoves}`
    );
    checks.push(`${targetMoves} alternating PvP moves synced`);

    // 5. History time-travel view & return to latest
    await alice.page.locator('button', { hasText: 'Show/hide history' }).click();
    await alice.page.locator('.game-info ol li button', { hasText: 'Go to move #1' }).click();
    const clickableWhileViewingHistory = await alice.page
      .locator('.game-board button.square.clickable')
      .count();
    assert(
      clickableWhileViewingHistory === 0,
      'Board squares must not be clickable while viewing historical move'
    );
    await alice.page
      .locator('.game-info ol li button', { hasText: `Go to move #${targetMoves}` })
      .click();
    checks.push('move history time-travel verified');

    // 6. Bidirectional chat (server delivers to opponent)
    const ts = Date.now();
    const msgFromAlice = `e2e-alice-${ts}`;
    const msgFromBob = `e2e-bob-${ts}`;
    await sendChatMessage(alice.page, msgFromAlice);
    await waitForChatMessage(bob.page, msgFromAlice, timeoutMs);
    await sendChatMessage(bob.page, msgFromBob);
    await waitForChatMessage(alice.page, msgFromBob, timeoutMs);
    checks.push('bidirectional chat delivered');

    // 7. Win resolution -> PostGameActions -> Play again
    const testStateBtn = alice.page.locator('button.test-state-button');
    if (await testStateBtn.isVisible()) {
      // Dev mode: use Set Almost Won shortcut -> Player O wins
      await testStateBtn.click();
      await Promise.all([
        waitForHistoryCount(alice.page, 1, timeoutMs),
        waitForHistoryCount(bob.page, 1, timeoutMs),
      ]);
      await bob.page.waitForFunction(
        () => {
          const text = document.querySelector('.game-info-panel .status')?.textContent ?? '';
          return text.includes('Next Player: O') && text.includes('Your turn');
        },
        null,
        { timeout: timeoutMs }
      );

      // In setAlmostWonTestState(), O wins meta-board by completing board 2 at square 2
      await clickBoardSquare(bob.page, 2, 2, timeoutMs);
      await Promise.all([
        bob.page.locator('.post-game-actions').waitFor({ state: 'visible', timeout: timeoutMs }),
        alice.page.locator('.post-game-actions').waitFor({ state: 'visible', timeout: timeoutMs }),
      ]);
      const bobWinStatus = await getStatusText(bob.page);
      const aliceLossStatus = await getStatusText(alice.page);
      assert(bobWinStatus.includes('Winner: O (You won!)'), `Unexpected Bob win text: "${bobWinStatus}"`);
      assert(
        aliceLossStatus.includes('Winner: O (You lost)'),
        `Unexpected Alice loss text: "${aliceLossStatus}"`
      );
    } else {
      // Production: debug button is disabled, so reset and play a genuine 17-move win for X
      await alice.page.locator('button.reset-button').click();
      await Promise.all([
        waitForHistoryCount(alice.page, 1, timeoutMs),
        waitForHistoryCount(bob.page, 1, timeoutMs),
      ]);
      for (let idx = 0; idx < GENUINE_X_WIN_MOVES.length; idx += 1) {
        const [turn, boardIdx, squareIdx] = GENUINE_X_WIN_MOVES[idx];
        const mover = turn === 'X' ? alice.page : bob.page;
        await clickBoardSquare(mover, boardIdx, squareIdx, timeoutMs);
        const expectedLen = idx + 2;
        await Promise.all([
          waitForHistoryCount(alice.page, expectedLen, timeoutMs),
          waitForHistoryCount(bob.page, expectedLen, timeoutMs),
        ]);
      }
      await Promise.all([
        bob.page.locator('.post-game-actions').waitFor({ state: 'visible', timeout: timeoutMs }),
        alice.page.locator('.post-game-actions').waitFor({ state: 'visible', timeout: timeoutMs }),
      ]);
      const aliceWinStatus = await getStatusText(alice.page);
      const bobLossStatus = await getStatusText(bob.page);
      assert(aliceWinStatus.includes('Winner: X (You won!)'), `Unexpected Alice win text: "${aliceWinStatus}"`);
      assert(bobLossStatus.includes('Winner: X (You lost)'), `Unexpected Bob loss text: "${bobLossStatus}"`);
    }
    checks.push('win resolution & post-game UI verified');

    // Play again resets board and allows a fresh move
    await alice.page.locator('button.post-game-play-again').click();
    await Promise.all([
      alice.page.locator('.post-game-actions').waitFor({ state: 'hidden', timeout: timeoutMs }),
      bob.page.locator('.post-game-actions').waitFor({ state: 'hidden', timeout: timeoutMs }),
    ]);
    await waitForHistoryCount(alice.page, 1, timeoutMs);
    await playAnyLegalMove(alice.page, { seed: 3, opponentPage: bob.page, timeoutMs });
    checks.push('play-again reset & fresh move verified');

    // 8. Leave room cleanly closes room for both players
    await alice.page.locator('button.leave-room-button').click();
    await Promise.all([
      alice.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
      bob.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
    ]);
    checks.push('clean leave-room teardown');

    const errors = users.flatMap((u) => u.getErrors());
    if (errors.length > 0) {
      throw new Error(`Unexpected browser errors:\n${errors.join('\n')}`);
    }

    return {
      name: 'multi-user-pvp',
      status: 'PASS',
      users: users.length,
      durationMs: Date.now() - startedAt,
      checks,
    };
  } catch (err) {
    const screenshots = config.onFailureCapture
      ? await config.onFailureCapture('multi-user-pvp', users)
      : [];
    return {
      name: 'multi-user-pvp',
      status: 'FAIL',
      users: users.length,
      durationMs: Date.now() - startedAt,
      checks,
      error: err instanceof Error ? err.message : String(err),
      browserErrors: users.flatMap((u) => u.getErrors()),
      screenshots,
    };
  } finally {
    if (alice) await leaveRoomIfInRoom(alice.page);
    if (bob) await leaveRoomIfInRoom(bob.page);
    if (charlie) await leaveRoomIfInRoom(charlie.page);
    await Promise.all(users.map((u) => u.close()));
  }
}
