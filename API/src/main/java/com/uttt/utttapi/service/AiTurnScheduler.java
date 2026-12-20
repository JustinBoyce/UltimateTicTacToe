package com.uttt.utttapi.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import org.springframework.stereotype.Service;

import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.game.ai.AiMove;
import com.uttt.utttapi.game.ai.CompactBoard;
import com.uttt.utttapi.game.ai.UtttAiEngine;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class AiTurnScheduler {

    private static final long MIN_MOVE_DELAY_MS = 400L;
    private static final int WORKER_THREADS = 2;

    private final UtttAiEngine aiEngine = new UtttAiEngine();
    private final Map<String, ScheduledFuture<?>> pendingTasks = new ConcurrentHashMap<>();
    private final Map<String, Long> activeTaskIds = new ConcurrentHashMap<>();
    private final AtomicLong taskIdSeq = new AtomicLong(0);
    private final ScheduledExecutorService executor;

    public AiTurnScheduler() {
        AtomicInteger counter = new AtomicInteger(1);
        this.executor = Executors.newScheduledThreadPool(WORKER_THREADS, runnable -> {
            Thread thread = new Thread(runnable, "uttt-ai-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Computes an AI move off the Socket.IO event loop using an immutable {@link CompactBoard}
     * snapshot and delivers it after enforcing a minimum UX delay.
     */
    public void scheduleAiMove(
            String roomId,
            CompactBoard boardSnapshot,
            AiDifficulty difficulty,
            Consumer<AiMove> onMoveReady) {
        cancelPending(roomId);

        long taskId = taskIdSeq.incrementAndGet();
        activeTaskIds.put(roomId, taskId);
        long scheduledAtNanos = System.nanoTime();

        ScheduledFuture<?> future = executor.schedule(() -> {
            try {
                if (!isActiveTask(roomId, taskId)) {
                    return;
                }
                AiMove move = computeMoveSafely(roomId, boardSnapshot, difficulty);
                if (move == null || !isActiveTask(roomId, taskId)) {
                    return;
                }
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - scheduledAtNanos);
                long remainingMs = MIN_MOVE_DELAY_MS - elapsedMs;
                if (remainingMs > 0) {
                    ScheduledFuture<?> delayed = executor.schedule(() -> deliverIfActive(roomId, taskId, move, onMoveReady),
                            remainingMs, TimeUnit.MILLISECONDS);
                    if (isActiveTask(roomId, taskId)) {
                        pendingTasks.put(roomId, delayed);
                    } else {
                        delayed.cancel(false);
                    }
                } else {
                    deliverIfActive(roomId, taskId, move, onMoveReady);
                }
            } catch (Exception ex) {
                log.error("Unexpected failure while executing AI turn for room {}", roomId, ex);
            }
        }, 0, TimeUnit.MILLISECONDS);

        if (isActiveTask(roomId, taskId)) {
            pendingTasks.put(roomId, future);
        } else {
            future.cancel(false);
        }
    }

    public void cancelPending(String roomId) {
        if (roomId == null) {
            return;
        }
        activeTaskIds.remove(roomId);
        ScheduledFuture<?> existing = pendingTasks.remove(roomId);
        if (existing != null) {
            existing.cancel(false);
        }
    }

    private boolean isActiveTask(String roomId, long taskId) {
        Long current = activeTaskIds.get(roomId);
        return current != null && current == taskId;
    }

    private void deliverIfActive(String roomId, long taskId, AiMove move, Consumer<AiMove> onMoveReady) {
        if (activeTaskIds.remove(roomId, taskId)) {
            pendingTasks.remove(roomId);
            onMoveReady.accept(move);
        }
    }

    private AiMove computeMoveSafely(String roomId, CompactBoard boardSnapshot, AiDifficulty difficulty) {
        try {
            return aiEngine.chooseMove(boardSnapshot.copy(), difficulty, ThreadLocalRandom.current());
        } catch (Exception ex) {
            log.error("AI engine failed for room {} ({}); falling back to first legal move", roomId, difficulty, ex);
            int[] legal = new int[81];
            int count = boardSnapshot.copy().generateLegalMoves(legal);
            if (count <= 0) {
                return null;
            }
            return new AiMove(CompactBoard.decodeSquare(legal[0]), CompactBoard.decodeBoard(legal[0]));
        }
    }

    @PreDestroy
    public void shutdown() {
        activeTaskIds.clear();
        pendingTasks.clear();
        executor.shutdownNow();
    }
}
