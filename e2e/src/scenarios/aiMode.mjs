import { createUserSession } from '../browser.mjs';
import {
  getHistoryCount,
  getStatusText,
  leaveRoomIfInRoom,
  playAnyLegalMove,
  startAiGame,
  waitForHistoryAtLeast,
  waitForHistoryCount,
} from '../pageHelpers.mjs';

function assert(condition, message) {
  if (!condition) {
    throw new Error(`Assertion failed: ${message}`);
  }
}

export async function runAiModeScenario(browser, config) {
  const startedAt = Date.now();
  const users = [];
  const checks = [];
  const timeoutMs = config.timeoutMs;

  let fiona;
  let george;

  try {
    fiona = await createUserSession(browser, {
      label: 'fiona-ai-X',
      webUrl: config.webUrl,
      timeoutMs,
    });
    users.push(fiona);

    const hasAiUi = await fiona.page
      .locator('.ai-setup-section')
      .isVisible({ timeout: 2000 })
      .catch(() => false);
    if (!hasAiUi) {
      await Promise.all(users.map((u) => u.close()));
      return {
        name: 'ai-mode',
        status: 'SKIP',
        users: 1,
        durationMs: Date.now() - startedAt,
        checks: ['Play vs Computer UI not deployed on target'],
      };
    }

    george = await createUserSession(browser, {
      label: 'george-ai-O',
      webUrl: config.webUrl,
      timeoutMs,
    });
    users.push(george);

    // Run both AI games concurrently (Fiona as X vs Easy, George as O vs Medium)
    const runFiona = async () => {
      await startAiGame(fiona.page, {
        difficulty: 'Easy',
        preferredRole: 'X (First)',
        timeoutMs,
      });

      const badge = (await fiona.page.locator('.ai-badge').textContent()) ?? '';
      assert(badge.includes('Easy'), `Expected Easy AI badge, got "${badge}"`);
      const chatCount = await fiona.page.locator('.chat-container').count();
      assert(chatCount === 0, 'Chat panel should be hidden in AI mode');

      for (let turn = 0; turn < 2; turn += 1) {
        const afterHuman = await playAnyLegalMove(fiona.page, { seed: turn * 3 + 1, timeoutMs });
        // Wait for AI reply (history grows by 1 more)
        await waitForHistoryAtLeast(fiona.page, afterHuman + 1, timeoutMs);
      }

      // Verify Reset Board works in AI mode
      await fiona.page.locator('button.reset-button').click();
      await waitForHistoryCount(fiona.page, 1, timeoutMs);
      const resetStatus = await getStatusText(fiona.page);
      assert(
        resetStatus.includes('Next Player: X') && resetStatus.includes('(Your turn)'),
        `Unexpected status after AI reset: "${resetStatus}"`
      );

      await fiona.page.locator('button.leave-room-button').click();
      await fiona.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs });
    };

    const runGeorge = async () => {
      await startAiGame(george.page, {
        difficulty: 'Medium',
        preferredRole: 'O (Second)',
        timeoutMs,
      });

      const badge = (await george.page.locator('.ai-badge').textContent()) ?? '';
      assert(badge.includes('Medium'), `Expected Medium AI badge, got "${badge}"`);
      const chatCount = await george.page.locator('.chat-container').count();
      assert(chatCount === 0, 'Chat panel should be hidden in AI mode');

      // Computer plays first as X
      await waitForHistoryAtLeast(george.page, 2, timeoutMs);
      await george.page.waitForFunction(
        () => {
          const text = document.querySelector('.game-info-panel .status')?.textContent ?? '';
          return text.includes('Next Player: O') && text.includes('(Your turn)');
        },
        null,
        { timeout: timeoutMs }
      );

      const afterHuman = await playAnyLegalMove(george.page, { seed: 2, timeoutMs });
      await waitForHistoryAtLeast(george.page, afterHuman + 1, timeoutMs);
      const finalLen = await getHistoryCount(george.page);
      assert(finalLen >= 4, `Expected at least 4 history states for O vs AI, got ${finalLen}`);

      await george.page.locator('button.leave-room-button').click();
      await george.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs });
    };

    await Promise.all([runFiona(), runGeorge()]);
    checks.push('2 concurrent AI games (X vs Easy + O vs Medium)');
    checks.push('AI auto-opening move, counter-moves, reset, hidden chat verified');

    const errors = users.flatMap((u) => u.getErrors());
    if (errors.length > 0) {
      throw new Error(`Unexpected browser errors:\n${errors.join('\n')}`);
    }

    return {
      name: 'ai-mode',
      status: 'PASS',
      users: users.length,
      durationMs: Date.now() - startedAt,
      checks,
    };
  } catch (err) {
    const screenshots = config.onFailureCapture
      ? await config.onFailureCapture('ai-mode', users)
      : [];
    return {
      name: 'ai-mode',
      status: 'FAIL',
      users: users.length,
      durationMs: Date.now() - startedAt,
      checks,
      error: err instanceof Error ? err.message : String(err),
      browserErrors: users.flatMap((u) => u.getErrors()),
      screenshots,
    };
  } finally {
    if (fiona) await leaveRoomIfInRoom(fiona.page);
    if (george) await leaveRoomIfInRoom(george.page);
    await Promise.all(users.map((u) => u.close()));
  }
}
