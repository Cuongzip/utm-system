package com.utm.simulation.simulation.application;

import com.utm.starter.service.SystemTokenService;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationEvent;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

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

    public SimulationStatePersistenceService(
            SimulationSessionRepository sessionRepository,
            SimulationEventRepository eventRepository,
            SimulationMapper simulationMapper,
            SimulationRuntimeRegistry runtimeRegistry,
            SystemTokenService systemTokenService,
            TransactionTemplate transactionTemplate) {
        this.sessionRepository = sessionRepository;
        this.eventRepository = eventRepository;
        this.simulationMapper = simulationMapper;
        this.runtimeRegistry = runtimeRegistry;
        this.systemTokenService = systemTokenService;
        this.transactionTemplate = transactionTemplate;
    }

    public <T> T runInTransactionResult(Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    public void persistRuntimeState(RuntimeSnapshot snapshot) {
        boolean isTerminal = snapshot.status() == SimulationStatus.COMPLETED
                || snapshot.status() == SimulationStatus.STOPPED;
        int maxAttempts = isTerminal ? 2 : 1;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                runInTransactionResult(() -> {
                    sessionRepository.findById(snapshot.sessionId()).ifPresent(s -> {
                        s.setStatus(snapshot.status());
                        boolean isC2Loitering = "c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                                && !snapshot.failsafeRerouteActive();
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
                        sessionRepository.save(s);
                    });
                    return null;
                });
                return;
            } catch (OptimisticLockingFailureException ex) {
                if (attempt < maxAttempts) {
                    log.debug("Retrying terminal simulation state save after optimistic lock conflict for '{}'",
                            snapshot.sessionId());
                } else {
                    log.warn("Optimistic lock conflict persisting simulation state for session '{}': {}",
                            snapshot.sessionId(), ex.getMessage());
                }
            } catch (Exception ex) {
                log.warn("Failed to persist simulation state for session '{}': {}",
                        snapshot.sessionId(), ex.getMessage());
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
