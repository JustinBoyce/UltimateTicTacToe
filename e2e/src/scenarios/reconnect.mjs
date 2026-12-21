import { createUserSession } from '../browser.mjs';
import {
  createRoom,
  getHeaderStatusText,
  joinRoom,
  leaveRoomIfInRoom,
  playAnyLegalMove,
  waitForConnected,
  waitForGameStarted,
  waitForHistoryCount,
} from '../pageHelpers.mjs';

function assert(condition, message) {
  if (!condition) {
    throw new Error(`Assertion failed: ${message}`);
  }
}

export async function runReconnectScenario(browser, config) {
  const startedAt = Date.now();
  const users = [];
  const checks = [];
  const timeoutMs = config.timeoutMs;

  let dana;
  let eli;

  try {
    [dana, eli] = await Promise.all([
      createUserSession(browser, { label: 'dana-X', webUrl: config.webUrl, timeoutMs }),
      createUserSession(browser, { label: 'eli-O', webUrl: config.webUrl, timeoutMs }),
    ]);
    users.push(dana, eli);

    const { roomId } = await createRoom(dana.page, timeoutMs);
    await joinRoom(eli.page, roomId, { timeoutMs });
    await Promise.all([
      waitForGameStarted(dana.page, timeoutMs),
      waitForGameStarted(eli.page, timeoutMs),
    ]);

    // Play 2 moves so state history has 3 entries before reload
    await playAnyLegalMove(dana.page, { seed: 2, opponentPage: eli.page, timeoutMs });
    await playAnyLegalMove(eli.page, { seed: 4, opponentPage: dana.page, timeoutMs });
    checks.push(`2 moves played in room ${roomId}`);

    // Verify sessionStorage has saved room token
    const storedSession = await eli.page.evaluate(() => {
      const raw = window.sessionStorage.getItem('uttt_room_session');
      return raw ? JSON.parse(raw) : null;
    });
    assert(
      storedSession?.roomId === roomId &&
        storedSession?.playerRole === 'O' &&
        typeof storedSession?.playerToken === 'string' &&
        storedSession.playerToken.length > 10,
      `Expected valid sessionStorage room session, got ${JSON.stringify(storedSession)}`
    );
    checks.push('sessionStorage room token verified');

    // Trigger real browser reload on Eli
    await eli.page.reload({ waitUntil: 'domcontentloaded', timeout: timeoutMs });
    await waitForConnected(eli.page, timeoutMs);
    await waitForGameStarted(eli.page, timeoutMs);

    // Wait for Eli's state & header reconnect confirmation
    await waitForHistoryCount(eli.page, 3, timeoutMs);
    await eli.page.waitForFunction(
      (expectedRoom) => {
        const roomText = document.querySelector('.room-id')?.textContent ?? '';
        const roleText = document.querySelector('.player-role')?.textContent ?? '';
        return roomText.includes(expectedRoom) && roleText.includes('O');
      },
      roomId,
      { timeout: timeoutMs }
    );
    await dana.page.waitForFunction(
      () => {
        const status = document.querySelector('.app-header .status-text')?.textContent ?? '';
        return status.includes('reconnected');
      },
      null,
      { timeout: timeoutMs }
    );
    const eliStatus = await getHeaderStatusText(eli.page);
    assert(
      eliStatus.toLowerCase().includes('reconnected'),
      `Expected Eli reconnect banner, got "${eliStatus}"`
    );
    checks.push('browser reload auto-reconnected with full board state');

    // Confirm gameplay resumes smoothly in both directions
    await playAnyLegalMove(dana.page, { seed: 6, opponentPage: eli.page, timeoutMs });
    await playAnyLegalMove(eli.page, { seed: 8, opponentPage: dana.page, timeoutMs });
    checks.push('post-reconnect moves synced both ways');

    // Clean teardown
    await dana.page.locator('button.leave-room-button').click();
    await Promise.all([
      dana.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
      eli.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
    ]);
    checks.push('clean leave-room teardown');

    const errors = users.flatMap((u) => u.getErrors());
    if (errors.length > 0) {
      throw new Error(`Unexpected browser errors:\n${errors.join('\n')}`);
    }

    return {
      name: 'reconnect',
      status: 'PASS',
      users: users.length,
      durationMs: Date.now() - startedAt,
      checks,
    };
  } catch (err) {
    const screenshots = config.onFailureCapture
      ? await config.onFailureCapture('reconnect', users)
      : [];
    return {
      name: 'reconnect',
      status: 'FAIL',
      users: users.length,
      durationMs: Date.now() - startedAt,
      checks,
      error: err instanceof Error ? err.message : String(err),
      browserErrors: users.flatMap((u) => u.getErrors()),
      screenshots,
    };
  } finally {
    if (dana) await leaveRoomIfInRoom(dana.page);
    if (eli) await leaveRoomIfInRoom(eli.page);
    await Promise.all(users.map((u) => u.close()));
  }
}
