import { createUserSession } from '../browser.mjs';
import {
  clickBoardSquare,
  createRoom,
  getStatusText,
  joinRoom,
  leaveRoomIfInRoom,
  sendChatMessage,
  waitForChatMessage,
  waitForConnected,
  waitForGameStarted,
  waitForHistoryCount,
} from '../pageHelpers.mjs';

function assert(condition, message) {
  if (!condition) {
    throw new Error(`Assertion failed: ${message}`);
  }
}

async function devSignIn(page, profile, timeoutMs) {
  await page.evaluate((p) => {
    if (typeof window.__utttDevLogin !== 'function') {
      throw new Error('window.__utttDevLogin is not available (Vite dev mode required)');
    }
    window.__utttDevLogin(p);
  }, profile);
  await page
    .locator('.account-profile-pill .account-pill-name', { hasText: profile.displayName })
    .waitFor({ state: 'visible', timeout: timeoutMs });
}

// Genuine 17-move PvP game where X wins boards 0, 1, 2 (top row) with zero collisions.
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

export async function runAccountsScenario(browser, config) {
  const startedAt = Date.now();
  if (config.env === 'prod') {
    return {
      name: 'accounts',
      status: 'SKIP',
      users: 0,
      durationMs: 0,
      checks: ['skipped on prod (dev login is disabled in production)'],
    };
  }

  const users = [];
  const checks = [];
  const timeoutMs = config.timeoutMs;
  const runId = Date.now().toString(36);

  let alice;
  let bob;

  try {
    [alice, bob] = await Promise.all([
      createUserSession(browser, { label: 'acct-alice', webUrl: config.webUrl, timeoutMs }),
      createUserSession(browser, { label: 'acct-bob', webUrl: config.webUrl, timeoutMs }),
    ]);
    users.push(alice, bob);

    // 1. Sign in both users via local dev-login (exercises real user upsert + hashed user_sessions)
    const aliceInitialName = `Alice ${runId.slice(-4)}`;
    const aliceRenamed = `Captain ${runId.slice(-4)}`;
    const bobName = `Bob ${runId.slice(-4)}`;

    await Promise.all([
      devSignIn(
        alice.page,
        {
          subject: `e2e-alice-${runId}`,
          displayName: aliceInitialName,
          email: `alice-${runId}@example.com`,
        },
        timeoutMs
      ),
      devSignIn(
        bob.page,
        {
          subject: `e2e-bob-${runId}`,
          displayName: bobName,
          email: `bob-${runId}@example.com`,
        },
        timeoutMs
      ),
    ]);
    checks.push('both users signed in with backend sessions');

    // 2. Reload Alice's page -> verify session auto-restores via Socket.IO handshake auth
    await alice.page.reload({ waitUntil: 'domcontentloaded', timeout: timeoutMs });
    await waitForConnected(alice.page, timeoutMs);
    await alice.page
      .locator('.account-profile-pill .account-pill-name', { hasText: aliceInitialName })
      .waitFor({ state: 'visible', timeout: timeoutMs });
    checks.push('session persisted across page reload via handshake auth');

    // 3. Edit Alice's display name in AccountModal
    await alice.page.locator('.account-profile-pill').click();
    await alice.page.locator('.account-modal').waitFor({ state: 'visible', timeout: timeoutMs });
    await alice.page.locator('#account-display-name').fill(aliceRenamed);
    await alice.page.locator('.account-save-button').click();
    await alice.page
      .locator('.account-profile-pill .account-pill-name', { hasText: aliceRenamed })
      .waitFor({ state: 'visible', timeout: timeoutMs });
    await alice.page.locator('.modal-close-button').click();
    await alice.page.locator('.account-modal').waitFor({ state: 'hidden', timeout: timeoutMs });
    checks.push('custom display name updated & persisted');

    // 4. Create & join PvP room -> verify MatchPlayersBar & Chat show display names
    const created = await createRoom(alice.page, timeoutMs);
    await joinRoom(bob.page, created.roomId, { timeoutMs });
    await Promise.all([
      waitForGameStarted(alice.page, timeoutMs),
      waitForGameStarted(bob.page, timeoutMs),
    ]);

    await alice.page
      .locator('.match-players-bar', { hasText: bobName })
      .waitFor({ state: 'visible', timeout: timeoutMs });
    await bob.page
      .locator('.match-players-bar', { hasText: aliceRenamed })
      .waitFor({ state: 'visible', timeout: timeoutMs });
    checks.push('room player bar displays authenticated names');

    const chatText = `hello-from-alice-${runId}`;
    await sendChatMessage(alice.page, chatText);
    await waitForChatMessage(bob.page, chatText, timeoutMs);
    const bobSenderText = (await bob.page.locator('.chat-message-sender').first().textContent()) ?? '';
    assert(
      bobSenderText.includes(aliceRenamed),
      `Expected Bob chat sender to include "${aliceRenamed}", got "${bobSenderText}"`
    );
    checks.push('chat displays authoritative sender display name');

    // 5. Play genuine 17-move win for Alice (X) so match is recorded in official stats
    for (let idx = 0; idx < GENUINE_X_WIN_MOVES.length; idx += 1) {
      const [turn, boardIdx, squareIdx] = GENUINE_X_WIN_MOVES[idx];
      const mover = turn === 'X' ? alice.page : bob.page;
      await clickBoardSquare(mover, boardIdx, squareIdx, timeoutMs);
      const expectedHistoryLen = idx + 2;
      await Promise.all([
        waitForHistoryCount(alice.page, expectedHistoryLen, timeoutMs),
        waitForHistoryCount(bob.page, expectedHistoryLen, timeoutMs),
      ]);
    }

    await Promise.all([
      alice.page.locator('.post-game-actions').waitFor({ state: 'visible', timeout: timeoutMs }),
      bob.page.locator('.post-game-actions').waitFor({ state: 'visible', timeout: timeoutMs }),
    ]);
    const aliceFinalStatus = await getStatusText(alice.page);
    assert(
      aliceFinalStatus.includes('Winner: X (You won!)'),
      `Expected Alice X win, got "${aliceFinalStatus}"`
    );
    checks.push('genuine 17-move PvP win completed');

    // 6. Leave room -> verify stats & match history in AccountModal for both Alice (1W) and Bob (1L)
    await alice.page.locator('button.post-game-back-lobby').click();
    await Promise.all([
      alice.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
      bob.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
    ]);

    await alice.page
      .locator('.account-lobby-stats-strip', { hasText: '1W' })
      .waitFor({ state: 'visible', timeout: timeoutMs });
    await alice.page.locator('.account-lobby-profile-button').click();
    await alice.page
      .locator('.match-history-item', { hasText: bobName })
      .waitFor({ state: 'visible', timeout: timeoutMs });
    const aliceOutcome = (
      await alice.page.locator('.match-history-item .match-outcome-badge').first().textContent()
    )?.trim();
    assert(aliceOutcome === 'WIN', `Expected Alice history outcome WIN, got "${aliceOutcome}"`);

    await bob.page.locator('.account-profile-pill').click();
    await bob.page
      .locator('.match-history-item', { hasText: aliceRenamed })
      .waitFor({ state: 'visible', timeout: timeoutMs });
    const bobOutcome = (
      await bob.page.locator('.match-history-item .match-outcome-badge').first().textContent()
    )?.trim();
    assert(bobOutcome === 'LOSS', `Expected Bob history outcome LOSS, got "${bobOutcome}"`);
    checks.push('stats and match history recorded for winner and loser');

    // 7. Sign out Alice -> verify localStorage cleared & guest UI restored
    await alice.page.locator('.account-signout-button').click();
    await alice.page.locator('.modal-close-button').click();
    await alice.page.locator('.account-signin-header-button').waitFor({ state: 'visible', timeout: timeoutMs });
    const remainingToken = await alice.page.evaluate(() =>
      localStorage.getItem('uttt_auth_session_token')
    );
    assert(remainingToken === null, 'Expected auth token cleared from localStorage on sign-out');
    checks.push('sign-out revokes session and restores guest mode');

    const errors = users.flatMap((u) => u.getErrors());
    if (errors.length > 0) {
      throw new Error(`Unexpected browser errors:\n${errors.join('\n')}`);
    }

    return {
      name: 'accounts',
      status: 'PASS',
      users: users.length,
      durationMs: Date.now() - startedAt,
      checks,
    };
  } catch (err) {
    const screenshots = config.onFailureCapture
      ? await config.onFailureCapture('accounts', users)
      : [];
    return {
      name: 'accounts',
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
    await Promise.all(users.map((u) => u.close()));
  }
}
