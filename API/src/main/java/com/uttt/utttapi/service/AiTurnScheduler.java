package com.uttt.utttapi.service;

import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.uttt.utttapi.game.CompactBoard;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.game.ai.AiMove;
import com.uttt.utttapi.game.ai.UtttAiEngine;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class AiTurnScheduler {

    private static final long MIN_MOVE_DELAY_MS = 400L;
    private static final int SEARCH_THREADS = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors()));
    private static final int DELIVERY_THREADS = 2;
    public static final int DEFAULT_MAX_QUEUE_CAPACITY = 64;

    private final UtttAiEngine aiEngine = new UtttAiEngine();
    private final Map<String, ScheduledTaskState> activeTasks = new ConcurrentHashMap<>();
    private final AtomicLong taskIdSeq = new AtomicLong(0);
    private final ExecutorService searchExecutor;
    private final ScheduledExecutorService deliveryExecutor;

    public AiTurnScheduler() {
        this(DEFAULT_MAX_QUEUE_CAPACITY);
    }

    @Autowired
    public AiTurnScheduler(
            @Value("${uttt.ai.search-queue-capacity:" + DEFAULT_MAX_QUEUE_CAPACITY + "}") int maxQueueCapacity) {
        int boundedCapacity = Math.max(1, maxQueueCapacity);
        AtomicInteger searchCounter = new AtomicInteger(1);
        this.searchExecutor = new ThreadPoolExecutor(
                SEARCH_THREADS,
                SEARCH_THREADS,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(boundedCapacity),
                runnable -> {
                    Thread thread = new Thread(runnable, "uttt-ai-search-" + searchCounter.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());

        AtomicInteger deliveryCounter = new AtomicInteger(1);
        this.deliveryExecutor = Executors.newScheduledThreadPool(DELIVERY_THREADS, runnable -> {
            Thread thread = new Thread(runnable, "uttt-ai-delivery-" + deliveryCounter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Computes an AI move off the Socket.IO event loop using an immutable {@link CompactBoard}
     * snapshot and delivers it on a separate delivery executor after enforcing a minimum UX delay.
     *
     * @return {@code true} if the move search was accepted into the bounded queue; {@code false} if rejected.
     */
    public boolean scheduleAiMove(
            String roomId,
            CompactBoard boardSnapshot,
            AiDifficulty difficulty,
            Consumer<AiMove> onMoveReady) {
        if (roomId == null) {
            return false;
        }
        ScheduledTaskState state = new ScheduledTaskState(taskIdSeq.incrementAndGet());
        ScheduledTaskState previous = activeTasks.put(roomId, state);
        if (previous != null) {
            previous.cancel();
        }
        long scheduledAtNanos = System.nanoTime();

        try {
            Future<?> searchFuture = searchExecutor.submit(
                    () -> runSearch(roomId, state, boardSnapshot, difficulty, scheduledAtNanos, onMoveReady));
            if (!state.setSearchFuture(searchFuture)) {
                searchFuture.cancel(false);
            }
            return true;
        } catch (RejectedExecutionException ex) {
            state.cancel();
            activeTasks.remove(roomId, state);
            log.warn("Rejected AI search task for room {} because the AI search queue is full", roomId);
            return false;
        }
    }

    public void cancelPending(String roomId) {
        if (roomId == null) {
            return;
        }
        ScheduledTaskState existing = activeTasks.remove(roomId);
        if (existing != null) {
            existing.cancel();
        }
    }

    private void runSearch(
            String roomId,
            ScheduledTaskState state,
            CompactBoard boardSnapshot,
            AiDifficulty difficulty,
            long scheduledAtNanos,
            Consumer<AiMove> onMoveReady) {
        try {
            if (!state.isActive()) {
                return;
            }
            AiMove move = computeMoveSafely(roomId, boardSnapshot, difficulty);
            if (move == null || !state.isActive()) {
                activeTasks.remove(roomId, state);
                return;
            }
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - scheduledAtNanos);
            long remainingMs = Math.max(0L, MIN_MOVE_DELAY_MS - elapsedMs);
            ScheduledFuture<?> deliveryFuture = deliveryExecutor.schedule(
                    () -> deliverIfActive(roomId, state, move, onMoveReady),
                    remainingMs,
                    TimeUnit.MILLISECONDS);
            if (!state.setDeliveryFuture(deliveryFuture)) {
                deliveryFuture.cancel(false);
            }
        } catch (Exception ex) {
            activeTasks.remove(roomId, state);
            log.error("Unexpected failure while executing AI turn for room {}", roomId, ex);
        }
    }

    private void deliverIfActive(
            String roomId,
            ScheduledTaskState state,
            AiMove move,
            Consumer<AiMove> onMoveReady) {
        if (!activeTasks.remove(roomId, state) || !state.isActive()) {
            return;
        }
        try {
            onMoveReady.accept(move);
        } catch (Exception ex) {
            log.error("Failed to deliver AI move {} for room {}", move, roomId, ex);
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
        activeTasks.values().forEach(ScheduledTaskState::cancel);
        activeTasks.clear();
        searchExecutor.shutdownNow();
        deliveryExecutor.shutdownNow();
    }

    private static final class ScheduledTaskState {
        @SuppressWarnings("unused")
        final long taskId;
        private boolean cancelled;
        private Future<?> searchFuture;
        private ScheduledFuture<?> deliveryFuture;

        ScheduledTaskState(long taskId) {
            this.taskId = taskId;
        }

        synchronized boolean isActive() {
            return !cancelled;
        }

        synchronized boolean setSearchFuture(Future<?> future) {
            if (cancelled) {
                return false;
            }
            this.searchFuture = future;
            return true;
        }

        synchronized boolean setDeliveryFuture(ScheduledFuture<?> future) {
            if (cancelled) {
                return false;
            }
            this.deliveryFuture = future;
            return true;
        }

        synchronized void cancel() {
            cancelled = true;
            if (searchFuture != null) {
                searchFuture.cancel(false);
            }
            if (deliveryFuture != null) {
                deliveryFuture.cancel(false);
            }
        }
    }
}
