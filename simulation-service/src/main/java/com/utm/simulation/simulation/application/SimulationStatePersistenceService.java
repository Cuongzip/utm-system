package com.utm.simulation.simulation.application;

import com.utm.starter.service.SystemTokenService;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.RuntimeSnapshotBatchBuffer;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationEvent;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

@Component
@Slf4j
public class SimulationStatePersistenceService {

    private final SimulationSessionRepository sessionRepository;
    private final SimulationEventRepository eventRepository;
    private final SimulationMapper simulationMapper;
    private final SimulationRuntimeRegistry runtimeRegistry;
    private final SystemTokenService systemTokenService;
    private final TransactionTemplate transactionTemplate;
    private final long stateFlushIntervalMs;
    private final RuntimeSnapshotBatchBuffer batchBuffer = new RuntimeSnapshotBatchBuffer(10_000);

    public SimulationStatePersistenceService(
            SimulationSessionRepository sessionRepository,
            SimulationEventRepository eventRepository,
            SimulationMapper simulationMapper,
            SimulationRuntimeRegistry runtimeRegistry,
            SystemTokenService systemTokenService,
            TransactionTemplate transactionTemplate,
            @Value("${utm.simulation.state-flush-interval-ms:1000}") long stateFlushIntervalMs) {
        this.sessionRepository = sessionRepository;
        this.eventRepository = eventRepository;
        this.simulationMapper = simulationMapper;
        this.runtimeRegistry = runtimeRegistry;
        this.systemTokenService = systemTokenService;
        this.transactionTemplate = transactionTemplate;
        this.stateFlushIntervalMs = Math.max(0L, stateFlushIntervalMs);
    }

    @PostConstruct
    public void startBatchFlusher() {
        if (stateFlushIntervalMs <= 0L || runtimeRegistry == null) {
            return;
        }
        batchBuffer.enable(runtimeRegistry.scheduleAtFixedRate(
                () -> batchBuffer.dispatchFlush(
                        runtimeRegistry.getTickExecutor(),
                        batch -> persistRuntimeStatesBatch(batch, true)),
                stateFlushIntervalMs,
                stateFlushIntervalMs));
    }

    @PreDestroy
    public void stopAndFlush() {
        List<RuntimeSnapshot> remaining = batchBuffer.stopAndDrain();
        if (!remaining.isEmpty()) {
            persistRuntimeStatesBatch(remaining, true);
        }
    }

    public <T> T runInTransactionResult(Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    public void enqueueOrPersistRuntimeState(RuntimeSnapshot snapshot) {
        if (snapshot == null || snapshot.sessionId() == null) {
            return;
        }
        if (!batchBuffer.isEnabled() || RuntimeSnapshotBatchBuffer.isTerminal(snapshot.status()) || !batchBuffer.offer(snapshot)) {
            persistRuntimeState(snapshot);
        }
    }

    public void discardPendingSnapshot(String sessionId) {
        batchBuffer.remove(sessionId);
    }

    public int flushPendingSnapshots() {
        List<RuntimeSnapshot> drained = batchBuffer.drainAll();
        return drained.isEmpty() ? 0 : persistRuntimeStatesBatch(drained, true);
    }

    public int persistRuntimeStatesBatch(Collection<RuntimeSnapshot> snapshots) {
        return persistRuntimeStatesBatch(snapshots, false);
    }

    private int persistRuntimeStatesBatch(Collection<RuntimeSnapshot> snapshots, boolean skipPausedOverride) {
        if (snapshots == null || snapshots.isEmpty()) {
            return 0;
        }
        Map<String, RuntimeSnapshot> byId = new LinkedHashMap<>(snapshots.size());
        for (RuntimeSnapshot snap : snapshots) {
            if (snap != null && snap.sessionId() != null) {
                byId.put(snap.sessionId(), snap);
                batchBuffer.removeExact(snap.sessionId(), snap);
            }
        }
        if (byId.isEmpty()) {
            return 0;
        }
        try {
            Integer savedCount = runInTransactionResult(() -> {
                List<SimulationSession> found = sessionRepository.findAllById(byId.keySet());
                List<SimulationSession> toSave = new ArrayList<>(found.size());
                for (SimulationSession entity : found) {
                    RuntimeSnapshot snap = entity != null ? byId.get(entity.getId()) : null;
                    if (snap != null && !RuntimeSnapshotBatchBuffer.shouldSkipStaleSnapshot(entity.getStatus(), snap.status(), skipPausedOverride)) {
                        RuntimeSnapshotBatchBuffer.applySnapshot(entity, snap);
                        toSave.add(entity);
                    }
                }
                if (!toSave.isEmpty()) {
                    sessionRepository.saveAll(toSave);
                }
                return toSave.size();
            });
            return savedCount != null ? savedCount : 0;
        } catch (OptimisticLockingFailureException ex) {
            log.debug("Optimistic lock conflict in batched simulation state save ({} snapshots); retrying individually", byId.size());
        } catch (Exception ex) {
            log.warn("Batched simulation state save failed ({} snapshots): {}; retrying individually", byId.size(), ex.getMessage());
        }
        for (RuntimeSnapshot snap : byId.values()) {
            persistRuntimeState(snap);
        }
        return byId.size();
    }

    public void persistRuntimeState(RuntimeSnapshot snapshot) {
        if (snapshot == null || snapshot.sessionId() == null) {
            return;
        }
        batchBuffer.remove(snapshot.sessionId());
        int maxAttempts = RuntimeSnapshotBatchBuffer.isTerminal(snapshot.status()) ? 2 : 1;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                runInTransactionResult(() -> {
                    sessionRepository.findById(snapshot.sessionId()).ifPresent(s -> {
                        if (!RuntimeSnapshotBatchBuffer.shouldSkipStaleSnapshot(s.getStatus(), snapshot.status(), false)) {
                            RuntimeSnapshotBatchBuffer.applySnapshot(s, snapshot);
                            sessionRepository.save(s);
                        }
                    });
                    return null;
                });
                return;
            } catch (OptimisticLockingFailureException ex) {
                if (attempt < maxAttempts) {
                    log.debug("Retrying terminal simulation state save after optimistic lock conflict for '{}'", snapshot.sessionId());
                } else {
                    log.warn("Optimistic lock conflict persisting simulation state for session '{}': {}", snapshot.sessionId(), ex.getMessage());
                }
            } catch (Exception ex) {
                log.warn("Failed to persist simulation state for session '{}': {}", snapshot.sessionId(), ex.getMessage());
                return;
            }
        }
    }

    public SimulationSession syncWithRuntime(SimulationSession session) {
        SimulationSessionRuntime runtime = runtimeRegistry.getById(session.getId());
        if (runtime == null) {
            return session;
        }
        RuntimeSnapshot snapshot;
        runtime.lock.lock();
        try {
            snapshot = runtime.snapshot();
        } finally {
            runtime.lock.unlock();
        }
        boolean isC2Loitering = "c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                && !snapshot.failsafeRerouteActive();
        SimulationSession detachedCopy = simulationMapper.copyWithRuntime(
                session,
                snapshot.status(),
                isC2Loitering ? 0.0 : snapshot.speed(),
                snapshot.timeScale(),
                snapshot.currentLat(),
                snapshot.currentLon(),
                snapshot.currentAlt(),
                snapshot.currentHeading(),
                "c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                        ? snapshot.lastReportedBattery()
                        : snapshot.currentBattery(),
                snapshot.progress(),
                snapshot.cumulativeTraveled(),
                snapshot.currentSegment(),
                snapshot.activeScenario());
        return detachedCopy != null ? detachedCopy : session;
    }

    public SimulationEvent recordEvent(
            String sessionId,
            String eventType,
            String scenario,
            String message,
            String severity,
            Map<String, Object> configJson) {
        SimulationEvent event = simulationMapper.toEventEntity(
                sessionId, eventType, scenario, message, severity, configJson);
        return eventRepository.save(event);
    }

    public SimulationSession persistAutoSession(
            String flightId, String missionId, String droneId,
            java.util.List<com.utm.simulation.simulation.api.viewmodel.client.WaypointVm> waypointVms,
            double totalDist, double startLat, double startLon, double startAlt,
            double startHeading, double startBattery, boolean startsFromGround) {
        var createVm = new com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionCreateVm(
                flightId, 15.0, 1.0, startBattery, missionId, droneId, waypointVms, 1.0);
        SimulationSession entity = simulationMapper.toEntity(createVm);
        if (entity == null) {
            return null;
        }
        entity.setDroneId(droneId);
        entity.setFlightId(flightId);
        entity.setMissionId(missionId);
        entity.setFlightPhase(startsFromGround ? "TAKEOFF" : "CRUISE");
        entity.setTickRate(1.0);
        entity.setWaypoints(waypointVms);
        entity.setStatus(SimulationStatus.RUNNING);
        entity.setSpeed(15.0);
        entity.setTimeScale(1.0);
        entity.setCurrentLat(startLat);
        entity.setCurrentLon(startLon);
        entity.setCurrentAlt(startAlt);
        entity.setCurrentHeading(startHeading);
        entity.setCurrentBattery(startBattery);
        entity.setTotalDistance(totalDist);
        return runInTransactionResult(() -> sessionRepository.saveAndFlush(entity));
    }

    public String extractCurrentBearerToken() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth && jwtAuth.getToken() != null) {
            return jwtAuth.getToken().getTokenValue();
        }
        return null;
    }

    public String resolveRuntimeBearerToken(SimulationSessionRuntime runtime) {
        if (systemTokenService != null) {
            String sysToken = systemTokenService.getSystemToken();
            if (sysToken != null && !sysToken.isBlank()) {
                return sysToken;
            }
        }
        return runtime != null ? runtime.bearerToken : null;
    }
}
