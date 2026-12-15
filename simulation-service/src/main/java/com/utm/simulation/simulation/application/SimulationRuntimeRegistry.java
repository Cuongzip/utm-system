package com.utm.simulation.simulation.application;

import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.infrastructure.telemetry.TelemetryBatchFlusher;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@Component
public class SimulationRuntimeRegistry {

    private final TelemetryBatchFlusher telemetryBatchFlusher;
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2,
            Thread.ofPlatform().daemon(true).name("sim-timer-", 0).factory());
    private final ExecutorService tickExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, SimulationSessionRuntime> activeRuntimes = new ConcurrentHashMap<>();
    private final Map<String, SimulationSessionRuntime> activeRuntimesByFlightId = new ConcurrentHashMap<>();
    private final Map<String, SimulationSessionRuntime> activeRuntimesByDroneId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReentrantLock> flightBootstrapLocks = new ConcurrentHashMap<>();

    public SimulationRuntimeRegistry(TelemetryBatchFlusher telemetryBatchFlusher) {
        this.telemetryBatchFlusher = telemetryBatchFlusher;
    }

    @PostConstruct
    public void startBatchFlusher() {
        telemetryBatchFlusher.start(scheduler, tickExecutor);
    }

    public ExecutorService getTickExecutor() {
        return tickExecutor;
    }

    public ReentrantLock acquireFlightLock(String flightId) {
        while (true) {
            ReentrantLock lock = flightBootstrapLocks.computeIfAbsent(flightId, k -> new ReentrantLock());
            lock.lock();
            if (flightBootstrapLocks.get(flightId) == lock) {
                return lock;
            }
            lock.unlock();
        }
    }

    public void releaseFlightLock(String flightId, ReentrantLock lock) {
        try {
            if (!lock.hasQueuedThreads()) {
                flightBootstrapLocks.remove(flightId, lock);
            }
        } finally {
            lock.unlock();
        }
    }

    public void register(SimulationSessionRuntime runtime) {
        activeRuntimes.put(runtime.sessionId, runtime);
        if (runtime.flightId != null && !runtime.flightId.isBlank()) {
            activeRuntimesByFlightId.put(runtime.flightId, runtime);
        }
        if (runtime.droneId != null && !runtime.droneId.isBlank()) {
            activeRuntimesByDroneId.put(runtime.droneId, runtime);
        }
    }

    public SimulationSessionRuntime registerIfAbsent(SimulationSessionRuntime runtime) {
        SimulationSessionRuntime prev = activeRuntimes.putIfAbsent(runtime.sessionId, runtime);
        if (prev != null) {
            return prev;
        }
        if (runtime.flightId != null && !runtime.flightId.isBlank()) {
            activeRuntimesByFlightId.put(runtime.flightId, runtime);
        }
        if (runtime.droneId != null && !runtime.droneId.isBlank()) {
            activeRuntimesByDroneId.put(runtime.droneId, runtime);
        }
        return null;
    }

    public SimulationSessionRuntime unregister(String sessionId) {
        SimulationSessionRuntime removed = activeRuntimes.remove(sessionId);
        if (removed != null) {
            removeSecondaryIndexes(removed);
        }
        return removed;
    }

    public void unregister(String sessionId, SimulationSessionRuntime expected) {
        if (activeRuntimes.remove(sessionId, expected)) {
            removeSecondaryIndexes(expected);
        }
    }

    public SimulationSessionRuntime getById(String sessionId) {
        return activeRuntimes.get(sessionId);
    }

    public SimulationSessionRuntime getByFlightId(String flightId) {
        return activeRuntimesByFlightId.get(flightId);
    }

    public SimulationSessionRuntime findActive(String flightId, String droneId) {
        if (flightId != null && !flightId.isBlank()) {
            SimulationSessionRuntime byFlight = activeRuntimesByFlightId.get(flightId);
            if (byFlight != null && activeRuntimes.get(byFlight.sessionId) == byFlight) {
                return byFlight;
            }
        }
        if (droneId != null && !droneId.isBlank()) {
            SimulationSessionRuntime byDrone = activeRuntimesByDroneId.get(droneId);
            if (byDrone != null && activeRuntimes.get(byDrone.sessionId) == byDrone) {
                return byDrone;
            }
        }
        return null;
    }

    public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long initialDelayMs, long periodMs) {
        return scheduler.scheduleAtFixedRate(task, initialDelayMs, periodMs, TimeUnit.MILLISECONDS);
    }

    public void suspendScheduledTicker(String sessionId) {
        SimulationSessionRuntime runtime = activeRuntimes.get(sessionId);
        if (runtime == null) {
            return;
        }
        synchronized (runtime.tickLifecycleMonitor) {
            runtime.tickerSuspended = true;
        }
        runtime.lock.lock();
        try {
            runtime.cancelFutures(false);
            runtime.scheduledFuture = null;
        } finally {
            runtime.lock.unlock();
        }
        synchronized (runtime.tickLifecycleMonitor) {
            boolean interrupted = false;
            while (runtime.tickInFlight.get()) {
                try {
                    runtime.tickLifecycleMonitor.wait();
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @PreDestroy
    public void cleanup() {
        telemetryBatchFlusher.stopAndClear();
        scheduler.shutdownNow();
        tickExecutor.shutdownNow();
    }

    private void removeSecondaryIndexes(SimulationSessionRuntime runtime) {
        if (runtime.flightId != null && !runtime.flightId.isBlank()) {
            activeRuntimesByFlightId.remove(runtime.flightId, runtime);
        }
        if (runtime.droneId != null && !runtime.droneId.isBlank()) {
            activeRuntimesByDroneId.remove(runtime.droneId, runtime);
        }
    }
}
