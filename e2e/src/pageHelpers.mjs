export async function waitForConnected(page, timeoutMs = 15000) {
  await page.locator('.status-indicator.connected').waitFor({ state: 'visible', timeout: timeoutMs });
}

export async function createRoom(page, timeoutMs = 15000) {
  await page.locator('button.room-button-create').click();
  const roomBadge = page.locator('.room-id');
  await roomBadge.waitFor({ state: 'visible', timeout: timeoutMs });
  const badgeText = (await roomBadge.textContent())?.trim() ?? '';
  const match = badgeText.match(/Room:\s*([A-Z0-9]+)/i);
  if (!match) {
    throw new Error(`Could not parse room ID from badge: "${badgeText}"`);
  }
  const roleText = (await page.locator('.player-role').textContent())?.trim() ?? '';
  return {
    roomId: match[1].toUpperCase(),
    roleText,
  };
}

export async function joinRoom(page, roomId, { expectError = false, timeoutMs = 15000 } = {}) {
  const input = page.locator('#join-room-code');
  await input.fill('');
  await input.fill(roomId);
  await page.locator('.room-input-group button.room-button:not(.room-button-create)').click();

  if (expectError) {
    const err = page.locator('.error-message');
    await err.waitFor({ state: 'visible', timeout: timeoutMs });
    return { errorText: (await err.textContent())?.trim() ?? '' };
  }

  await page.locator('.room-id').waitFor({ state: 'visible', timeout: timeoutMs });
  const roleText = (await page.locator('.player-role').textContent())?.trim() ?? '';
  return {
    roomId: roomId.toUpperCase(),
    roleText,
  };
}

export async function waitForGameStarted(page, timeoutMs = 15000) {
  await page.locator('.game-board').waitFor({ state: 'visible', timeout: timeoutMs });
  await page.locator('.game-info-panel .status').waitFor({ state: 'visible', timeout: timeoutMs });
}

export async function getHistoryCount(page) {
  return page.locator('.game-info ol li').count();
}

export async function waitForHistoryCount(page, expectedCount, timeoutMs = 15000) {
  await page.waitForFunction(
    (target) => document.querySelectorAll('.game-info ol li').length === target,
    expectedCount,
    { timeout: timeoutMs }
  );
}

export async function waitForHistoryAtLeast(page, minCount, timeoutMs = 15000) {
  await page.waitForFunction(
    (target) => document.querySelectorAll('.game-info ol li').length >= target,
    minCount,
    { timeout: timeoutMs }
  );
}

export async function getStatusText(page) {
  return ((await page.locator('.game-info-panel .status').textContent()) ?? '').trim();
}

export async function getHeaderStatusText(page) {
  return ((await page.locator('.app-header .status-text').textContent()) ?? '').trim();
}

/**
 * Clicks a legal clickable square on the current player's turn and waits for
 * history length to advance on this page (and optionally opponent page).
 */
export async function playAnyLegalMove(page, { seed = 0, opponentPage = null, timeoutMs = 15000 } = {}) {
  const beforeLen = await getHistoryCount(page);
  const clickable = page.locator('.game-board button.square.clickable');
  await clickable.first().waitFor({ state: 'visible', timeout: timeoutMs });
  const count = await clickable.count();
  if (count === 0) {
    throw new Error('No clickable squares available for move');
  }
  const index = Math.abs(seed) % count;
  await clickable.nth(index).click();

  const expectedLen = beforeLen + 1;
  await waitForHistoryCount(page, expectedLen, timeoutMs);
  if (opponentPage) {
    await waitForHistoryCount(opponentPage, expectedLen, timeoutMs);
  }
  return expectedLen;
}

/**
 * Clicks a specific (boardIndex, squareIndex) cell (0-based, matching UltimateTicTacToe.java j and i).
 */
export async function clickBoardSquare(page, boardIndex, squareIndex, timeoutMs = 15000) {
  const board = page.locator('.game-board .grid > div').nth(boardIndex);
  const square = board.locator('button.square').nth(squareIndex);
  await square.waitFor({ state: 'visible', timeout: timeoutMs });
  await square.click();
}

export async function sendChatMessage(page, message) {
  const input = page.locator('#chat-message-input');
  await input.fill(message);
  await page.locator('.chat-send-button').click();
}

export async function waitForChatMessage(page, expectedText, timeoutMs = 15000) {
  await page
    .locator('.chat-message-text', { hasText: expectedText })
    .first()
    .waitFor({ state: 'visible', timeout: timeoutMs });
}

export async function startAiGame(
  page,
  { difficulty = 'Easy', preferredRole = 'X (First)', timeoutMs = 15000 } = {}
) {
  await page.locator('[aria-label="AI difficulty"] button', { hasText: difficulty }).click();
  await page.locator('[aria-label="Preferred mark"] button', { hasText: preferredRole }).click();
  await page.locator('button.ai-start-button').click();
  await page.locator('.ai-badge').waitFor({ state: 'visible', timeout: timeoutMs });
  await waitForGameStarted(page, timeoutMs);
}

/**
 * Cleanly leaves any active room so test runs never leave dangling rooms in Postgres/Supabase.
 */
export async function leaveRoomIfInRoom(page, timeoutMs = 8000) {
  try {
    const leaveBtn = page.locator('button.leave-room-button');
    if (await leaveBtn.isVisible({ timeout: 500 }).catch(() => false)) {
      await leaveBtn.click();
      await page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs });
      return true;
    }
    const backBtn = page.locator('button.post-game-back-lobby');
    if (await backBtn.isVisible({ timeout: 500 }).catch(() => false)) {
      await backBtn.click();
      await page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs });
      return true;
    }
  } catch {
    // Best-effort cleanup
  }
  return false;
}
