package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

@Slf4j
final class TelemetryForwardQueue {

    static final int FORWARD_BATCH_SIZE = 100;
    private static final int FORWARD_QUEUE_CAPACITY = 16_384;
    private static final int MAX_FORWARD_WORKERS = 4;
    private static final long FORWARD_COALESCE_WINDOW_NANOS = TimeUnit.MILLISECONDS.toNanos(2);
    private static final long DROP_WARN_INTERVAL_MS = 10_000L;

    private final Consumer<List<NormalizedTelemetryMessage>> batchHandler;
    private final BooleanSupplier hasAuxiliaryWork;
    private final Runnable auxiliaryWorkRunner;

    private final BlockingQueue<NormalizedTelemetryMessage> queue = new LinkedBlockingQueue<>(FORWARD_QUEUE_CAPACITY);
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicInteger activeWorkers = new AtomicInteger();
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final AtomicLong droppedCount = new AtomicLong();
    private final AtomicLong lastDropWarnMs = new AtomicLong();

    TelemetryForwardQueue(
            Consumer<List<NormalizedTelemetryMessage>> batchHandler,
            BooleanSupplier hasAuxiliaryWork,
            Runnable auxiliaryWorkRunner) {
        this.batchHandler = batchHandler;
        this.hasAuxiliaryWork = hasAuxiliaryWork;
        this.auxiliaryWorkRunner = auxiliaryWorkRunner;
    }

    boolean isStopped() {
        return stopped.get();
    }

    long getDroppedCount() {
        return droppedCount.get();
    }

    void enqueue(NormalizedTelemetryMessage msg, Instant now) {
        if (!queue.offer(msg)) {
            long dropped = droppedCount.incrementAndGet();
            long nowMs = now.toEpochMilli();
            long prevWarn = lastDropWarnMs.get();
            if (nowMs - prevWarn >= DROP_WARN_INTERVAL_MS && lastDropWarnMs.compareAndSet(prevWarn, nowMs)) {
                log.warn("Telemetry forwarding queue full (capacity={}); dropped {} packet(s) so far (latest device={})",
                        FORWARD_QUEUE_CAPACITY, dropped, msg.deviceId());
            }
            return;
        }
        ensureWorkerRunning();
    }

    void triggerAuxiliaryFlush() {
        ensureWorkerRunning();
    }

    void shutdown() {
        stopped.set(true);
        executor.shutdownNow();
        queue.clear();
    }

    private void ensureWorkerRunning() {
        while (!stopped.get()) {
            int active = activeWorkers.get();
            int queued = queue.size();
            if (queued == 0 && !hasAuxiliaryWork.getAsBoolean()) {
                return;
            }
            int desired = queued >= FORWARD_BATCH_SIZE ? MAX_FORWARD_WORKERS : 1;
            if (active >= desired) {
                return;
            }
            if (activeWorkers.compareAndSet(active, active + 1)) {
                try {
                    executor.execute(this::drainLoop);
                } catch (RejectedExecutionException ex) {
                    activeWorkers.decrementAndGet();
                    return;
                }
            }
        }
    }

    private void drainLoop() {
        List<NormalizedTelemetryMessage> batch = new ArrayList<>(FORWARD_BATCH_SIZE);
        try {
            while (!stopped.get()) {
                batch.clear();
                NormalizedTelemetryMessage first = queue.poll();
                if (first == null) {
                    if (hasAuxiliaryWork.getAsBoolean()) {
                        auxiliaryWorkRunner.run();
                        continue;
                    }
                    break;
                }
                batch.add(first);
                queue.drainTo(batch, FORWARD_BATCH_SIZE - 1);
                if (batch.size() < FORWARD_BATCH_SIZE) {
                    long deadline = System.nanoTime() + FORWARD_COALESCE_WINDOW_NANOS;
                    while (batch.size() < FORWARD_BATCH_SIZE && !stopped.get()) {
                        long remaining = deadline - System.nanoTime();
                        if (remaining <= 0L) {
                            break;
                        }
                        NormalizedTelemetryMessage next = queue.poll(remaining, TimeUnit.NANOSECONDS);
                        if (next == null) {
                            break;
                        }
                        batch.add(next);
                        queue.drainTo(batch, FORWARD_BATCH_SIZE - batch.size());
                    }
                }
                if (stopped.get()) {
                    break;
                }
                batchHandler.accept(batch);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            activeWorkers.decrementAndGet();
            if (!stopped.get() && (!queue.isEmpty() || hasAuxiliaryWork.getAsBoolean())) {
                ensureWorkerRunning();
            }
        }
    }
}
