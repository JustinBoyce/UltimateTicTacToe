import { createUserSession } from '../browser.mjs';
import {
  createRoom,
  joinRoom,
  leaveRoomIfInRoom,
  playAnyLegalMove,
  sendChatMessage,
  waitForChatMessage,
  waitForGameStarted,
} from '../pageHelpers.mjs';

function assert(condition, message) {
  if (!condition) {
    throw new Error(`Assertion failed: ${message}`);
  }
}

export async function runConcurrentRoomsScenario(browser, config) {
  const startedAt = Date.now();
  const roomCount = config.concurrentRooms;
  const timeoutMs = config.timeoutMs;
  const allUsers = [];
  const checks = [];

  try {
    const pairs = await Promise.all(
      Array.from({ length: roomCount }, async (_, idx) => {
        const roomNum = idx + 1;
        const [playerX, playerO] = await Promise.all([
          createUserSession(browser, {
            label: `room${roomNum}-X`,
            webUrl: config.webUrl,
            timeoutMs,
          }),
          createUserSession(browser, {
            label: `room${roomNum}-O`,
            webUrl: config.webUrl,
            timeoutMs,
          }),
        ]);
        allUsers.push(playerX, playerO);
        return { roomNum, playerX, playerO };
      })
    );

    const runId = Date.now();
    const roomIds = await Promise.all(
      pairs.map(async ({ roomNum, playerX, playerO }) => {
        const { roomId } = await createRoom(playerX.page, timeoutMs);
        await joinRoom(playerO.page, roomId, { timeoutMs });
        await Promise.all([
          waitForGameStarted(playerX.page, timeoutMs),
          waitForGameStarted(playerO.page, timeoutMs),
        ]);

        // Play 4 alternating moves concurrently across rooms
        for (let m = 0; m < 4; m += 1) {
          const mover = m % 2 === 0 ? playerX : playerO;
          const opp = m % 2 === 0 ? playerO : playerX;
          await playAnyLegalMove(mover.page, {
            seed: roomNum * 11 + m * 3,
            opponentPage: opp.page,
            timeoutMs,
          });
        }

        // Send unique room-scoped chat messages
        const tokenX = `r${roomNum}-x-${runId}`;
        const tokenO = `r${roomNum}-o-${runId}`;
        await sendChatMessage(playerX.page, tokenX);
        await waitForChatMessage(playerO.page, tokenX, timeoutMs);
        await sendChatMessage(playerO.page, tokenO);
        await waitForChatMessage(playerX.page, tokenO, timeoutMs);

        return { roomNum, roomId, tokenX, tokenO };
      })
    );

    // Verify all room IDs are unique
    const uniqueRoomIds = new Set(roomIds.map((r) => r.roomId));
    assert(
      uniqueRoomIds.size === roomCount,
      `Expected ${roomCount} unique room IDs, got ${[...uniqueRoomIds].join(', ')}`
    );

    // Verify zero cross-room chat leakage
    for (let i = 0; i < pairs.length; i += 1) {
      const { playerX, playerO } = pairs[i];
      const ownRoomNum = i + 1;
      const [xChatText, oChatText] = await Promise.all([
        playerX.page.locator('.chat-messages').textContent(),
        playerO.page.locator('.chat-messages').textContent(),
      ]);
      for (const other of roomIds) {
        if (other.roomNum === ownRoomNum) continue;
        assert(
          !(xChatText ?? '').includes(other.tokenO) && !(oChatText ?? '').includes(other.tokenX),
          `Cross-room chat leakage detected between room ${ownRoomNum} and room ${other.roomNum}`
        );
      }
    }

    // Teardown all rooms concurrently
    await Promise.all(
      pairs.map(async ({ playerX, playerO }) => {
        await playerX.page.locator('button.leave-room-button').click();
        await Promise.all([
          playerX.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
          playerO.page.locator('.room-manager').waitFor({ state: 'visible', timeout: timeoutMs }),
        ]);
      })
    );

    checks.push(`${roomCount} concurrent rooms (${roomCount * 2} simultaneous browser users)`);
    checks.push('unique room IDs, concurrent moves, and zero cross-room chat leakage verified');

    const errors = allUsers.flatMap((u) => u.getErrors());
    if (errors.length > 0) {
      throw new Error(`Unexpected browser errors:\n${errors.join('\n')}`);
    }

    return {
      name: 'concurrent-rooms',
      status: 'PASS',
      users: allUsers.length,
      durationMs: Date.now() - startedAt,
      checks,
    };
  } catch (err) {
    const screenshots = config.onFailureCapture
      ? await config.onFailureCapture('concurrent-rooms', allUsers)
      : [];
    return {
      name: 'concurrent-rooms',
      status: 'FAIL',
      users: allUsers.length,
      durationMs: Date.now() - startedAt,
      checks,
      error: err instanceof Error ? err.message : String(err),
      browserErrors: allUsers.flatMap((u) => u.getErrors()),
      screenshots,
    };
  } finally {
    await Promise.all(allUsers.map((u) => leaveRoomIfInRoom(u.page)));
    await Promise.all(allUsers.map((u) => u.close()));
  }
}
