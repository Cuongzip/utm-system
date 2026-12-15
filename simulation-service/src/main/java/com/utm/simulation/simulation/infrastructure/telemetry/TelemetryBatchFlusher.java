package com.utm.simulation.simulation.infrastructure.telemetry;

import com.utm.simulation.simulation.api.viewmodel.client.TelemetryPushVm;
import com.utm.simulation.simulation.infrastructure.client.TelemetryClientService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class TelemetryBatchFlusher {

    private static final long TELEMETRY_BATCH_FLUSH_MS = 100L;
    private static final int TELEMETRY_BATCH_MAX_SIZE = 100;
    private static final int TELEMETRY_QUEUE_MAX_SIZE = 1_000;

    private final TelemetryClientService telemetryClientService;
    private final ConcurrentLinkedQueue<QueuedTelemetry> telemetryBatchQueue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger queuedTelemetryCount = new AtomicInteger();
    private final AtomicBoolean telemetryFlushInFlight = new AtomicBoolean(false);
    private volatile boolean telemetryBatchFlushEnabled = false;

    public TelemetryBatchFlusher(TelemetryClientService telemetryClientService) {
        this.telemetryClientService = telemetryClientService;
    }

    public void start(ScheduledExecutorService scheduler, ExecutorService workerExecutor) {
        if (scheduler == null || scheduler.isShutdown()) {
            return;
        }
        telemetryBatchFlushEnabled = true;
        scheduler.scheduleAtFixedRate(
                () -> dispatchTelemetryBatchFlush(workerExecutor),
                TELEMETRY_BATCH_FLUSH_MS,
                TELEMETRY_BATCH_FLUSH_MS,
                TimeUnit.MILLISECONDS);
    }

    public void enqueueOrPush(TelemetryPushVm payload, String bearerToken, boolean synchronous) {
        if (payload == null) {
            return;
        }
        if (synchronous || !telemetryBatchFlushEnabled) {
            pushSingleTelemetry(payload, bearerToken);
            return;
        }
        while (queuedTelemetryCount.get() >= TELEMETRY_QUEUE_MAX_SIZE) {
            if (telemetryBatchQueue.poll() != null) {
                queuedTelemetryCount.decrementAndGet();
            } else {
                break;
            }
        }
        telemetryBatchQueue.offer(new QueuedTelemetry(payload, bearerToken));
        queuedTelemetryCount.incrementAndGet();
    }

    public void flushBatch() {
        while (true) {
            Map<String, List<TelemetryPushVm>> groupedByToken = null;
            int drained = 0;
            while (drained < TELEMETRY_BATCH_MAX_SIZE) {
                QueuedTelemetry item = telemetryBatchQueue.poll();
                if (item == null) {
                    break;
                }
                queuedTelemetryCount.decrementAndGet();
                if (groupedByToken == null) {
                    groupedByToken = new LinkedHashMap<>();
                }
                String tokenKey = (item.bearerToken() != null && !item.bearerToken().isBlank())
                        ? item.bearerToken()
                        : "";
                groupedByToken.computeIfAbsent(tokenKey, k -> new ArrayList<>()).add(item.payload());
                drained++;
            }
            if (groupedByToken == null) {
                return;
            }
            for (Map.Entry<String, List<TelemetryPushVm>> entry : groupedByToken.entrySet()) {
                String token = entry.getKey().isEmpty() ? null : entry.getKey();
                List<TelemetryPushVm> batch = entry.getValue();
                if (batch.size() == 1) {
                    pushSingleTelemetry(batch.getFirst(), token);
                } else {
                    telemetryClientService.pushTelemetryBatch(batch, token);
                }
            }
            if (drained < TELEMETRY_BATCH_MAX_SIZE) {
                return;
            }
        }
    }

    public void stopAndClear() {
        telemetryBatchFlushEnabled = false;
        telemetryBatchQueue.clear();
        queuedTelemetryCount.set(0);
    }

    private void dispatchTelemetryBatchFlush(ExecutorService workerExecutor) {
        if (queuedTelemetryCount.get() <= 0 || !telemetryFlushInFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            workerExecutor.execute(() -> {
                try {
                    flushBatch();
                } finally {
                    telemetryFlushInFlight.set(false);
                }
            });
        } catch (RejectedExecutionException ex) {
            telemetryFlushInFlight.set(false);
        }
    }

    private void pushSingleTelemetry(TelemetryPushVm payload, String bearerToken) {
        if (bearerToken != null && !bearerToken.isBlank()) {
            telemetryClientService.pushTelemetry(payload, bearerToken);
        } else {
            telemetryClientService.pushTelemetry(payload);
        }
    }

    private record QueuedTelemetry(TelemetryPushVm payload, String bearerToken) {
    }
}
