package com.utm.simulation.simulation.application;

import com.utm.simulation.simulation.application.SimulationTickSideEffectPublisher.TickEffects;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.external.ExternalTakeoverDetector;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.RejectedExecutionException;

@Component
@Slf4j
public class SimulationTickCoordinator {

    private final SimulationRuntimeRegistry runtimeRegistry;
    private final SimulationStatePersistenceService persistenceService;
    private final ExternalTakeoverDetector externalTakeoverDetector;
    private final SimulationTickStepProcessor stepProcessor;
    private final SimulationTickSideEffectPublisher sideEffectPublisher;
    private final long externalTakeoverCheckIntervalMs;

    public SimulationTickCoordinator(
            SimulationRuntimeRegistry runtimeRegistry,
            SimulationStatePersistenceService persistenceService,
            ExternalTakeoverDetector externalTakeoverDetector,
            SimulationTickStepProcessor stepProcessor,
            SimulationTickSideEffectPublisher sideEffectPublisher,
            @Value("${utm.simulation.external-takeover-check-interval-ms:10000}") long externalTakeoverCheckIntervalMs) {
        this.runtimeRegistry = runtimeRegistry;
        this.persistenceService = persistenceService;
        this.externalTakeoverDetector = externalTakeoverDetector;
        this.stepProcessor = stepProcessor;
        this.sideEffectPublisher = sideEffectPublisher;
        this.externalTakeoverCheckIntervalMs = Math.max(0L, externalTakeoverCheckIntervalMs);
    }

    public void dispatchSimulationTick(SimulationSessionRuntime runtime) {
        synchronized (runtime.tickLifecycleMonitor) {
            if (runtime.tickerSuspended || !runtime.tickInFlight.compareAndSet(false, true)) {
                return;
            }
        }
        try {
            runtimeRegistry.getTickExecutor().execute(() -> {
                try {
                    if (!runtime.tickerSuspended) {
                        runSimulationTick(runtime, false);
                    }
                } finally {
                    synchronized (runtime.tickLifecycleMonitor) {
                        runtime.tickInFlight.set(false);
                        runtime.tickLifecycleMonitor.notifyAll();
                    }
                }
            });
        } catch (Throwable ex) {
            synchronized (runtime.tickLifecycleMonitor) {
                runtime.tickInFlight.set(false);
                runtime.tickLifecycleMonitor.notifyAll();
            }
            if (!(ex instanceof RejectedExecutionException)) {
                throw ex;
            }
        }
    }

    public void stepSessionOnce(String sessionId) {
        SimulationSessionRuntime runtime = runtimeRegistry.getById(sessionId);
        if (runtime != null) {
            runSimulationTick(runtime, true);
        }
    }

    public void suspendScheduledTicker(String sessionId) {
        runtimeRegistry.suspendScheduledTicker(sessionId);
    }

    private void runSimulationTick(SimulationSessionRuntime runtime, boolean synchronousTelemetry) {
        try {
            if (handleExternalHardwareTakeover(runtime)) {
                return;
            }
            TickEffects effects = stepProcessor.executeLockedTick(runtime);
            if (effects != null) {
                sideEffectPublisher.flush(runtime, effects, synchronousTelemetry);
            }
        } catch (Exception ex) {
            log.error("Error in simulation tick for session '{}': {}", runtime.sessionId, ex.getMessage(), ex);
        }
    }

    private boolean handleExternalHardwareTakeover(SimulationSessionRuntime runtime) {
        if (runtime.status != SimulationStatus.RUNNING) {
            return false;
        }
        long nowMs = externalTakeoverDetector.currentTimeMillis();
        if (nowMs - runtime.lastExternalCheckMs < externalTakeoverCheckIntervalMs) {
            return false;
        }
        runtime.lastExternalCheckMs = nowMs;
        if (!externalTakeoverDetector.isExternalHardwareActiveForSweep(
                runtime.droneId, runtime.flightId, externalTakeoverCheckIntervalMs, runtimeRegistry.getTickExecutor())) {
            return false;
        }
        RuntimeSnapshot takeoverSnapshot = null;
        runtime.lock.lock();
        try {
            if (runtime.status == SimulationStatus.RUNNING) {
                runtime.status = SimulationStatus.STOPPED;
                runtime.cancelFutures(false);
                runtimeRegistry.unregister(runtime.sessionId, runtime);
                runtime.activeCommandIds.clear();
                runtime.activeCommandType = null;
                takeoverSnapshot = runtime.snapshot();
            }
        } finally {
            runtime.lock.unlock();
        }
        if (takeoverSnapshot != null) {
            persistenceService.persistRuntimeState(takeoverSnapshot);
            persistenceService.recordEvent(
                    runtime.sessionId, "EXTERNAL_HARDWARE_TAKEOVER", null,
                    "Simulation session automatically stopped because external hardware is active for drone '"
                            + runtime.droneId + "'",
                    "MEDIUM", null);
            log.info("Auto-stopped simulation session '{}' for drone '{}' (flight='{}'): external hardware takeover detected",
                    runtime.sessionId, runtime.droneId, runtime.flightId);
        }
        return true;
    }
}
