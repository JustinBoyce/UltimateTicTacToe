package com.uttt.utttapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.uttt.utttapi.game.CompactBoard;
import com.uttt.utttapi.game.ai.AiDifficulty;

class AiTurnSchedulerTest {

    private AiTurnScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new AiTurnScheduler();
    }

    @AfterEach
    void tearDown() {
        scheduler.shutdown();
    }

    @Test
    void reschedulingSameRoomCancelsPreviousTaskAndDeliversOnlyLatest() throws Exception {
        AtomicInteger firstDeliveries = new AtomicInteger(0);
        CountDownLatch secondDelivered = new CountDownLatch(1);
        CompactBoard board = new CompactBoard();

        scheduler.scheduleAiMove("ROOM01", board, AiDifficulty.EASY, move -> firstDeliveries.incrementAndGet());
        scheduler.scheduleAiMove("ROOM01", board, AiDifficulty.EASY, move -> secondDelivered.countDown());

        assertTrue(secondDelivered.await(3, TimeUnit.SECONDS), "Latest scheduled AI move was not delivered");
        Thread.sleep(500);
        assertEquals(0, firstDeliveries.get(), "Superseded AI move must not be delivered");
    }

    @Test
    void exceptionInDeliveryCallbackDoesNotBreakSubsequentDeliveries() throws Exception {
        CompactBoard board = new CompactBoard();
        CountDownLatch firstRan = new CountDownLatch(1);
        CountDownLatch secondRan = new CountDownLatch(1);

        scheduler.scheduleAiMove("ROOM02", board, AiDifficulty.EASY, move -> {
            firstRan.countDown();
            throw new RuntimeException("Simulated callback error");
        });
        assertTrue(firstRan.await(3, TimeUnit.SECONDS), "First delivery did not run");

        scheduler.scheduleAiMove("ROOM02", board, AiDifficulty.EASY, move -> secondRan.countDown());
        assertTrue(secondRan.await(3, TimeUnit.SECONDS), "Subsequent delivery after exception did not run");
    }

    @Test
    void boundedQueueRejectsOverflowCleanlyWithoutThrowing() {
        AiTurnScheduler tinyScheduler = new AiTurnScheduler(1);
        try {
            CompactBoard board = new CompactBoard();
            int rejected = 0;
            for (int i = 0; i < 20; i++) {
                boolean accepted = tinyScheduler.scheduleAiMove("OVERFLOW" + i, board, AiDifficulty.HARD, move -> {});
                if (!accepted) {
                    rejected++;
                }
            }
            assertTrue(rejected > 0, "Expected bounded AI queue to reject excess concurrent Hard searches");
        } finally {
            tinyScheduler.shutdown();
        }
    }
}
