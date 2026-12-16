package com.utm.simulation.simulation.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.contracts.kafka.event.FlightLifecycleEvent;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionCreateVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionVm;
import com.utm.simulation.simulation.domain.engine.SimulationStateMachine;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.client.FlightClientService;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationEvent;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

@Service
@Slf4j
public class SimulationLifecycleUseCase {

    private final SimulationSessionRepository sessionRepository;
    private final SimulationEventRepository eventRepository;
    private final SimulationMapper simulationMapper;
    private final FlightClientService flightClientService;
    private final SimulationRuntimeRegistry runtimeRegistry;
    private final SimulationStatePersistenceService persistenceService;
    private final SimulationSessionFactory sessionFactory;
    private final SimulationBootstrapUseCase bootstrapUseCase;
    private final SimulationTickCoordinator tickCoordinator;
    private final SimulationStateMachine stateMachine;

    public SimulationLifecycleUseCase(
            SimulationSessionRepository sessionRepository,
            SimulationEventRepository eventRepository,
            SimulationMapper simulationMapper,
            FlightClientService flightClientService,
            SimulationRuntimeRegistry runtimeRegistry,
            SimulationStatePersistenceService persistenceService,
            SimulationSessionFactory sessionFactory,
            SimulationBootstrapUseCase bootstrapUseCase,
            SimulationTickCoordinator tickCoordinator,
            SimulationStateMachine stateMachine) {
        this.sessionRepository = sessionRepository;
        this.eventRepository = eventRepository;
        this.simulationMapper = simulationMapper;
        this.flightClientService = flightClientService;
        this.runtimeRegistry = runtimeRegistry;
        this.persistenceService = persistenceService;
        this.sessionFactory = sessionFactory;
        this.bootstrapUseCase = bootstrapUseCase;
        this.tickCoordinator = tickCoordinator;
        this.stateMachine = stateMachine;
    }

    @PostConstruct
    public void recoverOrphanedSessions() {
        try {
            List<SimulationSession> orphaned = sessionRepository.findByStatusIn(
                    List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED));
            if (!orphaned.isEmpty()) {
                for (SimulationSession session : orphaned) {
                    session.setStatus(SimulationStatus.STOPPED);
                }
                sessionRepository.saveAll(orphaned);
                log.warn("Marked {} orphaned simulation sessions as STOPPED on startup", orphaned.size());
            }
        } catch (Exception ex) {
            log.warn("Failed to recover orphaned simulation sessions on startup: {}", ex.getMessage());
        }
    }

    public SimulationSessionVm createSession(SimulationSessionCreateVm createVm) {
        return sessionFactory.createSession(createVm, tickCoordinator::dispatchSimulationTick);
    }

    public void deleteSession(String id) {
        SimulationSession session = requireSession(id);
        boolean wasActive = stateMachine.isActiveStatus(session.getStatus());
        String linkedFlightId = session.getFlightId();

        SimulationSessionRuntime runtime = runtimeRegistry.unregister(id);
        if (runtime != null) {
            runtime.cancelFutures(true);
        }
        persistenceService.discardPendingSnapshot(id);

        persistenceService.runInTransactionResult(() -> {
            List<SimulationEvent> events = eventRepository.findBySessionIdOrderByCreatedOnAsc(id);
            if (!events.isEmpty()) {
                eventRepository.deleteAll(events);
            }
            sessionRepository.delete(session);
            return null;
        });
        if (wasActive && linkedFlightId != null && !linkedFlightId.isBlank()) {
            flightClientService.abortFlight(linkedFlightId, "Simulation session deleted while active");
        }
        log.info("Deleted simulation session '{}'", id);
    }

    @Transactional
    public SimulationSessionVm pauseSession(String id) {
        SimulationSession session = requireSession(id);
        assertAllowed(stateMachine.canPause(session.getStatus()));
        updateRuntimeStatus(id, SimulationStatus.PAUSED);
        persistenceService.discardPendingSnapshot(id);
        session.setStatus(SimulationStatus.PAUSED);
        SimulationSession saved = sessionRepository.save(session);
        persistenceService.recordEvent(id, "SESSION_PAUSED", null, "Simulation session temporarily paused", "LOW", null);
        log.info("Paused simulation session '{}'", id);
        return simulationMapper.toVm(saved);
    }

    @Transactional
    public SimulationSessionVm resumeSession(String id) {
        SimulationSession session = requireSession(id);
        SimulationSessionRuntime runtime = runtimeRegistry.getById(id);
        assertAllowed(stateMachine.canResume(session.getStatus(), runtime != null, id));
        runtime.lock.lock();
        try {
            runtime.status = SimulationStatus.RUNNING;
        } finally {
            runtime.lock.unlock();
        }
        session.setStatus(SimulationStatus.RUNNING);
        SimulationSession saved = sessionRepository.save(session);
        persistenceService.recordEvent(id, "SESSION_RESUMED", null, "Simulation session resumed flight path", "LOW", null);
        log.info("Resumed simulation session '{}'", id);
        return simulationMapper.toVm(saved);
    }

    @Transactional
    public SimulationSessionVm updateTimeScale(String id, Double timeScale) {
        SimulationSession session = requireSession(id);
        assertAllowed(stateMachine.canUpdateTimeScale(session.getStatus()));
        SimulationSessionRuntime runtime = runtimeRegistry.getById(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                runtime.timeScale = timeScale;
            } finally {
                runtime.lock.unlock();
            }
        }
        session.setTimeScale(timeScale);
        SimulationSession saved = sessionRepository.save(session);
        persistenceService.recordEvent(
                id, "TIME_SCALE_CHANGED", null, "Time scale updated to " + timeScale + "x", "LOW", null);
        log.info("Updated time scale for simulation session '{}' to {}x", id, timeScale);
        return simulationMapper.toVm(saved);
    }

    public SimulationSessionVm stopSession(String id) {
        SimulationSession session = requireSession(id);
        assertAllowed(stateMachine.canStop(session.getStatus()));
        SimulationSessionRuntime runtime = runtimeRegistry.unregister(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                runtime.status = SimulationStatus.STOPPED;
            } finally {
                runtime.lock.unlock();
            }
            runtime.cancelFutures(true);
        }
        persistenceService.discardPendingSnapshot(id);
        SimulationSession saved = persistenceService.runInTransactionResult(() -> {
            session.setStatus(SimulationStatus.STOPPED);
            SimulationSession persisted = sessionRepository.save(session);
            persistenceService.recordEvent(id, "SESSION_STOPPED", null, "Simulation session stopped by operator", "LOW", null);
            return persisted;
        });
        if (session.getFlightId() != null && !session.getFlightId().isBlank()) {
            flightClientService.abortFlight(session.getFlightId(), "Simulation session stopped by operator");
        }
        log.info("Stopped simulation session '{}'", id);
        return simulationMapper.toVm(saved);
    }

    public void handleFlightStarted(FlightLifecycleEvent event) {
        bootstrapUseCase.handleFlightStarted(event, tickCoordinator::dispatchSimulationTick);
    }

    public void handleFlightTerminated(String flightId, String eventType) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        String normalizedFlightId = flightId.trim();
        boolean isCompleted = FlightLifecycleEvent.FLIGHT_COMPLETED.equalsIgnoreCase(eventType);
        SimulationStatus targetStatus = stateMachine.targetStatusForTermination(isCompleted);
        ReentrantLock flightLock = runtimeRegistry.acquireFlightLock(normalizedFlightId);
        try {
            SimulationSessionRuntime indexed = runtimeRegistry.getByFlightId(normalizedFlightId);
            if (indexed == null || !stateMachine.isActiveStatus(indexed.status)) {
                return;
            }
            runtimeRegistry.unregister(indexed.sessionId);
            indexed.lock.lock();
            try {
                indexed.status = targetStatus;
                if (isCompleted) {
                    indexed.currentAlt = 0.0;
                    indexed.speed = 0.0;
                }
            } finally {
                indexed.lock.unlock();
            }
            indexed.cancelFutures(false);
            persistenceService.discardPendingSnapshot(indexed.sessionId);
            persistenceService.runInTransactionResult(() -> {
                sessionRepository.findById(indexed.sessionId).ifPresent(session -> {
                    session.setStatus(targetStatus);
                    if (isCompleted) {
                        session.setFlightPhase("LANDED");
                        session.setCurrentAlt(0.0);
                        session.setSpeed(0.0);
                    }
                    sessionRepository.save(session);
                });
                return null;
            });
            log.info("Terminated simulation session '{}' -> {} on {} for flight '{}'",
                    indexed.sessionId, targetStatus, eventType, normalizedFlightId);
        } finally {
            runtimeRegistry.releaseFlightLock(normalizedFlightId, flightLock);
        }
    }

    public void cleanup() {
        runtimeRegistry.cleanup();
    }

    private void updateRuntimeStatus(String id, SimulationStatus status) {
        SimulationSessionRuntime runtime = runtimeRegistry.getById(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                runtime.status = status;
            } finally {
                runtime.lock.unlock();
            }
        }
    }

    private SimulationSession requireSession(String id) {
        return sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));
    }

    private void assertAllowed(SimulationStateMachine.TransitionDecision decision) {
        if (!decision.allowed()) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason", decision.reason());
        }
    }
}
