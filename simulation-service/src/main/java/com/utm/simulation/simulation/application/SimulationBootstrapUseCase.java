package com.utm.simulation.simulation.application;

import com.utm.contracts.kafka.event.DroneCommandEvent;
import com.utm.contracts.kafka.event.FlightLifecycleEvent;
import com.utm.simulation.simulation.api.viewmodel.client.FlightDetailVm;
import com.utm.simulation.simulation.api.viewmodel.client.TelemetryLatestVm;
import com.utm.simulation.simulation.domain.engine.SimulationStateMachine;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.infrastructure.client.FlightClientService;
import com.utm.simulation.simulation.infrastructure.external.ExternalTakeoverDetector;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationModelConverter;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

@Component
@Slf4j
public class SimulationBootstrapUseCase {

    public record BootstrapAttempt(SimulationSessionRuntime runtime, boolean skippedForExternalHardware) {
    }

    private final SimulationSessionRepository sessionRepository;
    private final FlightClientService flightClientService;
    private final ExternalTakeoverDetector externalTakeoverDetector;
    private final SimulationRuntimeRegistry runtimeRegistry;
    private final SimulationStatePersistenceService persistenceService;
    private final SimulationWaypointResolver waypointResolver;
    private final UavKinematicsEngine kinematicsEngine;
    private final SimulationStateMachine stateMachine;

    public SimulationBootstrapUseCase(
            SimulationSessionRepository sessionRepository,
            FlightClientService flightClientService,
            ExternalTakeoverDetector externalTakeoverDetector,
            SimulationRuntimeRegistry runtimeRegistry,
            SimulationStatePersistenceService persistenceService,
            SimulationWaypointResolver waypointResolver,
            UavKinematicsEngine kinematicsEngine,
            SimulationStateMachine stateMachine) {
        this.sessionRepository = sessionRepository;
        this.flightClientService = flightClientService;
        this.externalTakeoverDetector = externalTakeoverDetector;
        this.runtimeRegistry = runtimeRegistry;
        this.persistenceService = persistenceService;
        this.waypointResolver = waypointResolver;
        this.kinematicsEngine = kinematicsEngine;
        this.stateMachine = stateMachine;
    }

    public void handleFlightStarted(FlightLifecycleEvent event, Consumer<SimulationSessionRuntime> tickDispatcher) {
        if (event == null || event.flightId() == null || event.flightId().isBlank()) {
            return;
        }
        String flightId = event.flightId().trim();
        ReentrantLock flightLock = runtimeRegistry.acquireFlightLock(flightId);
        try {
            if (runtimeRegistry.findActive(flightId, event.droneId()) != null
                    || sessionRepository.existsByFlightIdAndStatusIn(flightId, activeStatuses())) {
                return;
            }
            Optional<TelemetryLatestVm> latestOpt = externalTakeoverDetector.safeGetLatestFlightTelemetry(flightId);
            if (externalTakeoverDetector.isExternalHardwareActive(
                    event.droneId(), flightId, latestOpt, runtimeRegistry.getTickExecutor())) {
                return;
            }
            FlightDetailVm flight = flightClientService.getFlightDetail(flightId);
            if (flight == null || stateMachine.isNonSimulatableFlightStatus(flight.status())) {
                return;
            }
            String droneId = resolveDroneId(flight.droneId(), event.droneId());
            if (droneId == null || isResolvedDroneExternallyActive(droneId, event.droneId(), flightId)) {
                return;
            }
            if (runtimeRegistry.findActive(flightId, droneId) != null
                    || sessionRepository.existsByDroneIdAndStatusIn(droneId, activeStatuses())) {
                return;
            }

            List<SimulationWaypoint> rawWaypoints = SimulationModelConverter.toDomainWaypoints(
                    waypointResolver.resolveFlightWaypoints(flight));
            double totalDist = kinematicsEngine.calculateTotalDistance(rawWaypoints);
            if (totalDist < 10.0) {
                return;
            }
            double cruiseAlt = resolveCruiseAlt(flight, rawWaypoints);
            SimulationWaypoint rawFirst = rawWaypoints.getFirst();
            List<SimulationWaypoint> waypoints = kinematicsEngine.ensureGroundTakeoffWaypoints(
                    rawWaypoints, rawFirst.lat(), rawFirst.lon(), cruiseAlt);
            double startBattery = latestOpt.map(TelemetryLatestVm::batteryPercentage)
                    .filter(b -> b != null && b > 0.0).orElse(100.0);
            String resolvedFlightId = flight.id() != null && !flight.id().isBlank() ? flight.id() : flightId;

            SimulationSessionRuntime runtime = startAutoSession(
                    resolvedFlightId, event.missionId(), droneId, flight, waypoints, totalDist,
                    waypoints.getFirst().lat(), waypoints.getFirst().lon(), 0.0,
                    kinematicsEngine.resolveInitialHeading(waypoints), startBattery, cruiseAlt, true, false, tickDispatcher);
            if (runtime != null) {
                log.info("Auto-started VTOL simulation session '{}' for flight '{}' (drone '{}') on FLIGHT_STARTED",
                        runtime.sessionId, resolvedFlightId, droneId);
            }
        } catch (Exception ex) {
            log.warn("Failed to auto-start simulation session on FLIGHT_STARTED for flight '{}': {}",
                    flightId, ex.getMessage());
        } finally {
            runtimeRegistry.releaseFlightLock(flightId, flightLock);
        }
    }

    public BootstrapAttempt bootstrapRuntimeForCommand(
            DroneCommandEvent commandEvent, String cmdType, Consumer<SimulationSessionRuntime> tickDispatcher) {
        try {
            FlightDetailVm initialFlight = null;
            String lockFlightId = commandEvent.flightId() != null && !commandEvent.flightId().isBlank()
                    ? commandEvent.flightId().trim()
                    : null;
            if (lockFlightId == null && commandEvent.droneId() != null && !commandEvent.droneId().isBlank()) {
                initialFlight = flightClientService.findControllableFlightByDroneId(commandEvent.droneId().trim());
                if (initialFlight != null && initialFlight.id() != null && !initialFlight.id().isBlank()) {
                    lockFlightId = initialFlight.id().trim();
                }
            }
            if (lockFlightId == null) {
                return new BootstrapAttempt(null, false);
            }
            ReentrantLock flightLock = runtimeRegistry.acquireFlightLock(lockFlightId);
            try {
                SimulationSessionRuntime existing = runtimeRegistry.findActive(lockFlightId, commandEvent.droneId());
                if (existing != null) {
                    return new BootstrapAttempt(existing, false);
                }
                Optional<TelemetryLatestVm> latestOpt = externalTakeoverDetector.safeGetLatestFlightTelemetry(lockFlightId);
                if (externalTakeoverDetector.isExternalHardwareActive(
                        commandEvent.droneId(), lockFlightId, latestOpt, runtimeRegistry.getTickExecutor())) {
                    return new BootstrapAttempt(null, true);
                }
                FlightDetailVm flight = initialFlight != null ? initialFlight : flightClientService.getFlightDetail(lockFlightId);
                if (flight == null || flight.id() == null || flight.droneId() == null
                        || flight.droneId().isBlank() || flight.status() == null) {
                    return new BootstrapAttempt(null, false);
                }
                if (isResolvedDroneExternallyActive(flight.droneId(), commandEvent.droneId(), lockFlightId)) {
                    return new BootstrapAttempt(null, true);
                }
                flight = ensureFlightReadyForCommand(flight, cmdType);
                if (flight == null) {
                    return new BootstrapAttempt(null, false);
                }
                existing = runtimeRegistry.findActive(flight.id(), flight.droneId());
                if (existing != null) {
                    return new BootstrapAttempt(existing, false);
                }

                List<SimulationWaypoint> rawWaypoints = SimulationModelConverter.toDomainWaypoints(
                        waypointResolver.resolveFlightWaypoints(flight));
                double totalDist = kinematicsEngine.calculateTotalDistance(rawWaypoints);
                if (totalDist < 10.0) {
                    return new BootstrapAttempt(null, false);
                }
                SimulationWaypoint rawFirst = rawWaypoints.getFirst();
                double startLat = rawFirst.lat();
                double startLon = rawFirst.lon();
                double startAlt = "TAKEOFF".equals(cmdType) ? 0.0 : rawFirst.alt();
                Double telHeading = null;
                double startBattery = 100.0;
                if (!"TAKEOFF".equals(cmdType) && latestOpt.isPresent()) {
                    TelemetryLatestVm tel = latestOpt.get();
                    if (tel.latitude() != null && tel.longitude() != null) {
                        startLat = tel.latitude();
                        startLon = tel.longitude();
                    }
                    if (tel.altitude() != null && tel.altitude() > 0.0) {
                        startAlt = tel.altitude();
                    }
                    telHeading = tel.heading();
                    if (tel.batteryPercentage() != null && tel.batteryPercentage() > 0.0) {
                        startBattery = tel.batteryPercentage();
                    }
                }
                double cruiseAlt = resolveCruiseAlt(flight, rawWaypoints);
                boolean startsFromGround = startAlt <= 2.0;
                List<SimulationWaypoint> waypoints = startsFromGround
                        ? kinematicsEngine.ensureGroundTakeoffWaypoints(rawWaypoints, startLat, startLon, cruiseAlt)
                        : rawWaypoints;
                if (startsFromGround) {
                    startAlt = 0.0;
                }
                double startHeading = telHeading != null ? telHeading : kinematicsEngine.resolveInitialHeading(waypoints);
                SimulationSessionRuntime runtime = startAutoSession(
                        flight.id(), null, flight.droneId(), flight, waypoints, totalDist,
                        startLat, startLon, startAlt, startHeading, startBattery, cruiseAlt,
                        startsFromGround, true, tickDispatcher);
                if (runtime != null) {
                    log.info("Auto-attached on-demand simulation runtime '{}' for flight '{}' on C2 command {}",
                            runtime.sessionId, flight.id(), cmdType);
                }
                return new BootstrapAttempt(runtime, false);
            } finally {
                runtimeRegistry.releaseFlightLock(lockFlightId, flightLock);
            }
        } catch (Exception ex) {
            log.warn("Failed to auto-attach simulation runtime for command {}: {}", cmdType, ex.getMessage());
            return new BootstrapAttempt(null, false);
        }
    }

    private List<SimulationStatus> activeStatuses() {
        return List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED);
    }

    private String resolveDroneId(String flightDroneId, String eventDroneId) {
        if (flightDroneId != null && !flightDroneId.isBlank()) {
            return flightDroneId.trim();
        }
        return (eventDroneId != null && !eventDroneId.isBlank()) ? eventDroneId.trim() : null;
    }

    private double resolveCruiseAlt(FlightDetailVm flight, List<SimulationWaypoint> rawWaypoints) {
        return flight.cruisingAltitudeM() != null && flight.cruisingAltitudeM() > 0.0
                ? flight.cruisingAltitudeM()
                : kinematicsEngine.resolveFirstAirborneAltitude(rawWaypoints, 50.0);
    }

    private boolean isResolvedDroneExternallyActive(String resolvedDroneId, String eventDroneId, String flightId) {
        if (resolvedDroneId.equals(eventDroneId)) {
            return false;
        }
        return externalTakeoverDetector.safeHasActiveExternalConnection(resolvedDroneId, flightId)
                || externalTakeoverDetector.isRecentExternalTelemetry(
                        externalTakeoverDetector.safeGetLatestDroneTelemetry(resolvedDroneId).orElse(null), flightId);
    }

    private FlightDetailVm ensureFlightReadyForCommand(FlightDetailVm flight, String cmdType) {
        if (!stateMachine.isFlightStatusBootstrapEligible(flight.status(), cmdType)) {
            return null;
        }
        String fStatus = flight.status().trim().toLowerCase(Locale.ROOT);
        if ("TAKEOFF".equals(cmdType) && "authorized".equals(fStatus) && !flightClientService.startFlight(flight.id())) {
            FlightDetailVm refreshed = flightClientService.getFlightDetail(flight.id());
            if (refreshed == null || refreshed.status() == null
                    || !"active".equalsIgnoreCase(refreshed.status().trim())) {
                log.warn("Auto-attach TAKEOFF could not start authorized flight '{}'", flight.id());
                return null;
            }
            return refreshed;
        }
        return flight;
    }

    private SimulationSessionRuntime startAutoSession(
            String flightId, String missionId, String droneId, FlightDetailVm flight,
            List<SimulationWaypoint> waypoints, double totalDist,
            double startLat, double startLon, double startAlt, double startHeading,
            double startBattery, double cruiseAlt, boolean startsFromGround,
            boolean checkIfAbsent, Consumer<SimulationSessionRuntime> tickDispatcher) {
        SimulationSession saved = persistenceService.persistAutoSession(
                flightId, missionId, droneId, SimulationModelConverter.toWaypointVms(waypoints),
                totalDist, startLat, startLon, startAlt, startHeading, startBattery, startsFromGround);
        if (saved == null) {
            return null;
        }
        SimulationSessionRuntime runtime = new SimulationSessionRuntime(
                saved.getId(), saved.getDroneId(), saved.getFlightId(),
                saved.getStatus(), saved.getSpeed(), saved.getTimeScale(),
                startBattery, saved.getActiveScenario(), waypoints,
                persistenceService.extractCurrentBearerToken(),
                flight.departureHubId(), flight.arrivalHubId(),
                cruiseAlt, flight.lostC2LinkProcedure(),
                1.0, externalTakeoverDetector.currentTimeMillis());
        runtime.currentLat = startLat;
        runtime.currentLon = startLon;
        runtime.currentAlt = startAlt;
        runtime.currentHeading = startHeading;
        runtime.currentBattery = startBattery;
        runtime.lastReportedBattery = startBattery;
        runtime.takeoffClimbActive = startsFromGround;

        if (checkIfAbsent) {
            SimulationSessionRuntime prev = runtimeRegistry.registerIfAbsent(runtime);
            if (prev != null) {
                return prev;
            }
        } else {
            runtimeRegistry.register(runtime);
        }
        runtime.scheduledFuture = runtimeRegistry.scheduleAtFixedRate(
                () -> tickDispatcher.accept(runtime), 1000L, 1000L);
        return runtime;
    }
}
