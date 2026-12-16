package com.utm.simulation.simulation.infrastructure.persistence;

import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class RuntimeSnapshotBatchBuffer {

    private final int maxPending;
    private final ConcurrentHashMap<String, RuntimeSnapshot> pending = new ConcurrentHashMap<>();
    private final AtomicBoolean flushInFlight = new AtomicBoolean(false);
    private volatile boolean enabled = false;
    private volatile ScheduledFuture<?> flushFuture;

    public RuntimeSnapshotBatchBuffer(int maxPending) {
        this.maxPending = Math.max(1, maxPending);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void enable(ScheduledFuture<?> future) {
        this.enabled = true;
        this.flushFuture = future;
    }

    public boolean offer(RuntimeSnapshot snapshot) {
        String id = snapshot.sessionId();
        if (pending.size() >= maxPending && !pending.containsKey(id)) {
            return false;
        }
        pending.put(id, snapshot);
        return true;
    }

    public void remove(String sessionId) {
        if (sessionId != null) {
            pending.remove(sessionId);
        }
    }

    public void removeExact(String sessionId, RuntimeSnapshot expected) {
        if (sessionId != null && expected != null) {
            pending.remove(sessionId, expected);
        }
    }

    public List<RuntimeSnapshot> drainAll() {
        if (pending.isEmpty()) {
            return List.of();
        }
        List<String> keys = new ArrayList<>(pending.keySet());
        List<RuntimeSnapshot> drained = new ArrayList<>(keys.size());
        for (String key : keys) {
            RuntimeSnapshot snap = pending.remove(key);
            if (snap != null) {
                drained.add(snap);
            }
        }
        return drained;
    }

    public void dispatchFlush(ExecutorService executor, Consumer<List<RuntimeSnapshot>> flusher) {
        if (pending.isEmpty() || !flushInFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    List<RuntimeSnapshot> batch = drainAll();
                    if (!batch.isEmpty()) {
                        flusher.accept(batch);
                    }
                } finally {
                    flushInFlight.set(false);
                }
            });
        } catch (RejectedExecutionException ex) {
            flushInFlight.set(false);
        }
    }

    public List<RuntimeSnapshot> stopAndDrain() {
        enabled = false;
        ScheduledFuture<?> future = flushFuture;
        if (future != null) {
            future.cancel(false);
        }
        return drainAll();
    }

    public static void applySnapshot(SimulationSession s, RuntimeSnapshot snapshot) {
        s.setStatus(snapshot.status());
        boolean isC2Loitering = "c2_lost".equalsIgnoreCase(snapshot.activeScenario()) && !snapshot.failsafeRerouteActive();
        s.setSpeed(isC2Loitering ? 0.0 : snapshot.speed());
        s.setTimeScale(snapshot.timeScale());
        s.setCurrentLat(snapshot.currentLat());
        s.setCurrentLon(snapshot.currentLon());
        s.setCurrentAlt(snapshot.currentAlt());
        s.setCurrentHeading(snapshot.currentHeading());
        s.setCurrentBattery("c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                ? snapshot.lastReportedBattery()
                : snapshot.currentBattery());
        s.setProgress(snapshot.progress());
        s.setTraveledDistance(snapshot.cumulativeTraveled());
        s.setCurrentSegment(snapshot.currentSegment());
        s.setActiveScenario(snapshot.activeScenario());
        s.setFlightPhase(UavKinematicsEngine.computeFlightPhase(snapshot));
    }

    public static boolean isTerminal(SimulationStatus status) {
        return status == SimulationStatus.COMPLETED || status == SimulationStatus.STOPPED;
    }

    public static boolean shouldSkipStaleSnapshot(SimulationStatus current, SimulationStatus incoming, boolean skipPausedOverride) {
        if (isTerminal(current) && !isTerminal(incoming)) {
            return true;
        }
        return skipPausedOverride && current == SimulationStatus.PAUSED && incoming == SimulationStatus.RUNNING;
    }
}
