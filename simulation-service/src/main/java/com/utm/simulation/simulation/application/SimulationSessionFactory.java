package com.utm.simulation.simulation.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.DuplicatedException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.simulation.simulation.api.viewmodel.client.FlightDetailVm;
import com.utm.simulation.simulation.api.viewmodel.client.MissionSimulationVm;
import com.utm.simulation.simulation.api.viewmodel.client.WaypointVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionCreateVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionVm;
import com.utm.simulation.simulation.domain.engine.SimulationStateMachine;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.infrastructure.client.FlightClientService;
import com.utm.simulation.simulation.infrastructure.client.MissionClientService;
import com.utm.simulation.simulation.infrastructure.external.ExternalTakeoverDetector;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationModelConverter;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

@Component
@Slf4j
public class SimulationSessionFactory {

    private final SimulationSessionRepository sessionRepository;
    private final SimulationMapper simulationMapper;
    private final FlightClientService flightClientService;
    private final MissionClientService missionClientService;
    private final ExternalTakeoverDetector externalTakeoverDetector;
    private final SimulationRuntimeRegistry runtimeRegistry;
    private final SimulationStatePersistenceService persistenceService;
    private final SimulationWaypointResolver waypointResolver;
    private final UavKinematicsEngine kinematicsEngine;
    private final SimulationStateMachine stateMachine;

    public SimulationSessionFactory(
            SimulationSessionRepository sessionRepository,
            SimulationMapper simulationMapper,
            FlightClientService flightClientService,
            MissionClientService missionClientService,
            ExternalTakeoverDetector externalTakeoverDetector,
            SimulationRuntimeRegistry runtimeRegistry,
            SimulationStatePersistenceService persistenceService,
            SimulationWaypointResolver waypointResolver,
            UavKinematicsEngine kinematicsEngine,
            SimulationStateMachine stateMachine) {
        this.sessionRepository = sessionRepository;
        this.simulationMapper = simulationMapper;
        this.flightClientService = flightClientService;
        this.missionClientService = missionClientService;
        this.externalTakeoverDetector = externalTakeoverDetector;
        this.runtimeRegistry = runtimeRegistry;
        this.persistenceService = persistenceService;
        this.waypointResolver = waypointResolver;
        this.kinematicsEngine = kinematicsEngine;
        this.stateMachine = stateMachine;
    }

    public SimulationSessionVm createSession(
            SimulationSessionCreateVm createVm,
            Consumer<SimulationSessionRuntime> tickDispatcher) {
        String flightId = createVm.flightId();
        if (flightId != null && !flightId.isBlank()) {
            String lockKey = flightId.trim();
            ReentrantLock lock = runtimeRegistry.acquireFlightLock(lockKey);
            try {
                return createSessionInternal(createVm, tickDispatcher);
            } finally {
                runtimeRegistry.releaseFlightLock(lockKey, lock);
            }
        }
        return createSessionInternal(createVm, tickDispatcher);
    }

    private SimulationSessionVm createSessionInternal(
            SimulationSessionCreateVm createVm,
            Consumer<SimulationSessionRuntime> tickDispatcher) {
        String flightId = createVm.flightId();
        String missionId = createVm.missionId();
        boolean hasFlightId = flightId != null && !flightId.isBlank();
        boolean hasMissionId = missionId != null && !missionId.isBlank();
        boolean hasManualWaypoints = createVm.waypoints() != null && createVm.waypoints().size() >= 2;

        if (!hasFlightId && !hasMissionId && !hasManualWaypoints) {
            throw new BadRequestException(MessageCode.FLIGHT_NOT_FOUND, "id", "null");
        }

        String resolvedFlightId = null;
        String resolvedMissionId = hasMissionId ? missionId.trim() : null;
        String droneId = createVm.droneId();
        String departureHubId = null;
        String arrivalHubId = null;
        Double flightCruiseAlt = null;
        String lostC2LinkProcedure = null;
        List<WaypointVm> waypointVms;

        if (hasFlightId) {
            FlightDetailVm flight = flightClientService.getFlightDetail(flightId.trim());
            if (flight == null) {
                throw new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId);
            }
            if (stateMachine.isNonSimulatableFlightStatus(flight.status())) {
                throw new BadRequestException(
                        MessageCode.FLIGHT_NOT_SIMULATABLE, "flightId", flightId, "status", flight.status());
            }
            droneId = flight.droneId();
            departureHubId = flight.departureHubId();
            arrivalHubId = flight.arrivalHubId();
            flightCruiseAlt = flight.cruisingAltitudeM();
            lostC2LinkProcedure = flight.lostC2LinkProcedure();
            if (droneId == null || droneId.isBlank()) {
                throw new BadRequestException(MessageCode.DRONE_NOT_FOUND, "id",
                        flight.flightNumber() != null ? flight.flightNumber() : flightId);
            }
            guardActiveDroneAndFlight(droneId, flightId);
            waypointVms = waypointResolver.resolveFlightWaypoints(flight);
            if (kinematicsEngine.calculateTotalDistance(SimulationModelConverter.toDomainWaypoints(waypointVms)) < 10.0) {
                throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS);
            }
            resolvedFlightId = flight.id() != null ? flight.id() : flightId;
            ensureAuthorizedFlightStarted(flight, resolvedFlightId);
        } else if (hasMissionId) {
            var missionOpt = missionClientService != null
                    ? missionClientService.getMissionById(resolvedMissionId)
                    : Optional.<MissionSimulationVm>empty();
            if (missionOpt.isEmpty()) {
                throw new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", resolvedMissionId);
            }
            if (droneId == null || droneId.isBlank()) {
                droneId = missionOpt.get().droneId();
            }
            if (droneId == null || droneId.isBlank()) {
                throw new BadRequestException(MessageCode.DRONE_NOT_FOUND, "id", resolvedMissionId);
            }
            guardActiveDroneAndFlight(droneId, null);
            waypointVms = hasManualWaypoints
                    ? createVm.waypoints()
                    : missionClientService.toSimulationWaypoints(missionOpt.get());
            if (waypointVms.size() < 2) {
                throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS);
            }
        } else {
            if (droneId == null || droneId.isBlank()) {
                throw new BadRequestException(MessageCode.DRONE_NOT_FOUND, "id", "manual");
            }
            guardActiveDroneAndFlight(droneId, null);
            waypointVms = createVm.waypoints();
        }

        List<SimulationWaypoint> domainWaypoints = SimulationModelConverter.toDomainWaypoints(waypointVms);
        double totalDist = kinematicsEngine.calculateTotalDistance(domainWaypoints);
        if (totalDist < 10.0) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS);
        }

        SimulationWaypoint rawFirst = domainWaypoints.getFirst();
        boolean startsFromGround = rawFirst.alt() <= 2.0;
        double effectiveCruiseAlt = flightCruiseAlt != null && flightCruiseAlt > 0.0
                ? flightCruiseAlt
                : kinematicsEngine.resolveFirstAirborneAltitude(domainWaypoints, 50.0);
        if (startsFromGround) {
            domainWaypoints = kinematicsEngine.ensureGroundTakeoffWaypoints(
                    domainWaypoints, rawFirst.lat(), rawFirst.lon(), effectiveCruiseAlt);
            waypointVms = SimulationModelConverter.toWaypointVms(domainWaypoints);
        }

        SimulationWaypoint first = domainWaypoints.getFirst();
        double initialHeading = kinematicsEngine.resolveInitialHeading(domainWaypoints);

        SimulationSession entity = simulationMapper.toEntity(createVm);
        entity.setDroneId(droneId);
        entity.setFlightId(resolvedFlightId);
        entity.setMissionId(resolvedMissionId);
        entity.setFlightPhase("TAKEOFF");
        entity.setTickRate(createVm.tickRate());
        entity.setWaypoints(waypointVms);
        entity.setStatus(SimulationStatus.RUNNING);
        entity.setCurrentLat(first.lat());
        entity.setCurrentLon(first.lon());
        entity.setCurrentAlt(startsFromGround ? 0.0 : first.alt());
        entity.setCurrentHeading(initialHeading);
        entity.setTotalDistance(totalDist);

        SimulationSession saved = persistenceService.runInTransactionResult(() -> sessionRepository.saveAndFlush(entity));

        long tickPeriodMs = Math.max(100L, Math.round(1000.0 / createVm.tickRate()));
        SimulationSessionRuntime runtime = new SimulationSessionRuntime(
                saved.getId(), saved.getDroneId(), saved.getFlightId(),
                saved.getStatus(), saved.getSpeed(), saved.getTimeScale(),
                saved.getCurrentBattery(), saved.getActiveScenario(),
                domainWaypoints, persistenceService.extractCurrentBearerToken(),
                departureHubId, arrivalHubId, effectiveCruiseAlt, lostC2LinkProcedure,
                tickPeriodMs / 1000.0, externalTakeoverDetector.currentTimeMillis());
        runtime.takeoffClimbActive = startsFromGround;
        runtimeRegistry.register(runtime);
        scheduleAfterCommit(saved.getId(), runtime, tickPeriodMs, tickDispatcher);

        log.info("Initialized virtual flight simulation session '{}' for drone '{}' from flight '{}' at speed {} m/s (scale {}x)",
                saved.getId(), droneId, flightId, createVm.speed(), createVm.timeScale());
        return simulationMapper.toVm(saved);
    }

    private void guardActiveDroneAndFlight(String droneId, String flightId) {
        List<SimulationStatus> active = List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED);
        if (sessionRepository.existsByDroneIdAndStatusIn(droneId, active)) {
            throw new DuplicatedException(MessageCode.SIMULATION_ALREADY_ACTIVE, "droneId", droneId);
        }
        String trimmedFlightId = flightId != null ? flightId.trim() : null;
        if (trimmedFlightId != null
                && (sessionRepository.existsByFlightIdAndStatusIn(flightId, active)
                        || runtimeRegistry.findActive(trimmedFlightId, droneId) != null)) {
            throw new DuplicatedException(MessageCode.SIMULATION_ALREADY_ACTIVE, "flightId", flightId);
        }
        if (externalTakeoverDetector.isExternalHardwareActive(droneId, trimmedFlightId, runtimeRegistry.getTickExecutor())) {
            throw new DuplicatedException(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE, "droneId", droneId);
        }
    }

    private void ensureAuthorizedFlightStarted(FlightDetailVm flight, String resolvedFlightId) {
        if ("authorized".equalsIgnoreCase(flight.status()) && !flightClientService.startFlight(resolvedFlightId)) {
            FlightDetailVm refreshed = flightClientService.getFlightDetail(resolvedFlightId);
            if (refreshed == null || refreshed.status() == null
                    || !"active".equalsIgnoreCase(refreshed.status().trim())) {
                throw new BadRequestException(MessageCode.FLIGHT_NOT_SIMULATABLE,
                        "flightId", resolvedFlightId,
                        "reason", "Failed to start authorized flight before launching simulation");
            }
        }
    }

    private void scheduleAfterCommit(
            String sessionId,
            SimulationSessionRuntime runtime,
            long tickPeriodMs,
            Consumer<SimulationSessionRuntime> tickDispatcher) {
        Runnable scheduleTicks = () -> {
            if (runtimeRegistry.getById(sessionId) == runtime) {
                runtime.scheduledFuture = runtimeRegistry.scheduleAtFixedRate(
                        () -> tickDispatcher.accept(runtime), 0, tickPeriodMs);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    scheduleTicks.run();
                }

                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        runtimeRegistry.unregister(sessionId, runtime);
                        runtime.cancelFutures(true);
                    }
                }
            });
        } else {
            scheduleTicks.run();
        }
    }
}
