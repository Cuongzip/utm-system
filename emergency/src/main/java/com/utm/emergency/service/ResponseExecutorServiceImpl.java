package com.utm.emergency.service;

import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.emergency.kafka.EmergencyEventPublisher;
import com.utm.emergency.mapper.BlackboxEntryMapper;
import com.utm.emergency.mapper.EmergencyIncidentMapper;
import com.utm.emergency.model.BlackboxEntry;
import com.utm.emergency.model.EmergencyIncident;
import com.utm.emergency.model.IncidentTimelineEntry;
import com.utm.emergency.model.enumeration.EmergencySeverity;
import com.utm.emergency.model.enumeration.IncidentStatus;
import com.utm.emergency.model.enumeration.ResponseAction;
import com.utm.emergency.repository.BlackboxEntryRepository;
import com.utm.emergency.repository.EmergencyIncidentRepository;
import com.utm.emergency.service.client.AirspaceClientService;
import com.utm.emergency.service.client.DroneClientService;
import com.utm.emergency.service.client.FlightClientService;
import com.utm.emergency.service.client.HubClientService;
import com.utm.emergency.service.client.TelemetryClientService;
import com.utm.emergency.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.emergency.viewmodel.client.AirspaceCheckPathResponseVm;
import com.utm.emergency.viewmodel.client.AirspaceCheckPointClientVm;
import com.utm.emergency.viewmodel.client.DroneBriefVm;
import com.utm.emergency.viewmodel.client.FlightSummaryVm;
import com.utm.emergency.viewmodel.client.HubLocationVm;
import com.utm.emergency.viewmodel.client.TelemetryStreamVm;
import com.utm.emergency.viewmodel.incident.EmergencyNotificationVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.Optional;
import java.util.function.Supplier;

@Service
@Slf4j
public class ResponseExecutorServiceImpl implements ResponseExecutorService {

    private static final double DEFAULT_BATTERY_CAPACITY_WH = 500.0;
    private static final double DEFAULT_BATTERY_HEALTH_PCT = 95.0;
    private static final double DEFAULT_HOVER_POWER_W = 400.0;
    private static final double DEFAULT_CRUISE_POWER_W = 320.0;
    private static final double DEFAULT_CRUISE_SPEED_MS = 12.0;
    private static final double DEFAULT_WIND_TOLERANCE_MS = 12.0;
    private static final double RESERVE_BATTERY_PCT = 10.0;
    private static final double LANDING_HOVER_SECONDS = 90.0;
    private static final double CLIMB_SPEED_MPS = 4.0;
    private static final double CLIMB_POWER_MULTIPLIER = 1.25;
    private static final double WIND_DRAG_COEFFICIENT = 0.25;
    private static final double TAKEOFF_SAFE_CLEARANCE_M = 20.0;
    private static final double SLANT_CLIMB_GRADIENT = 0.30;
    private static final double MIN_SLANT_LEG_DISTANCE_M = 80.0;

    private final EmergencyIncidentRepository incidentRepo;
    private final BlackboxEntryRepository blackboxRepo;
    private final DroneClientService droneClient;
    private final FlightClientService flightClient;
    private final HubClientService hubClient;
    private final TelemetryClientService telemetryClient;
    private final EmergencyIncidentMapper incidentMapper;
    private final BlackboxEntryMapper blackboxMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final EmergencyEventPublisher emergencyEventPublisher;
    private static final ThreadLocal<FlightSummaryVm> PRELOADED_FLIGHT = new ThreadLocal<>();

    private final AirspaceClientService airspaceClient;
    private final TransactionTemplate transactionTemplate;

    public ResponseExecutorServiceImpl(
            EmergencyIncidentRepository incidentRepo,
            BlackboxEntryRepository blackboxRepo,
            DroneClientService droneClient,
            FlightClientService flightClient,
            HubClientService hubClient,
            TelemetryClientService telemetryClient,
            EmergencyIncidentMapper incidentMapper,
            BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate) {
        this(incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, null);
    }

    public ResponseExecutorServiceImpl(
            EmergencyIncidentRepository incidentRepo,
            BlackboxEntryRepository blackboxRepo,
            DroneClientService droneClient,
            FlightClientService flightClient,
            HubClientService hubClient,
            TelemetryClientService telemetryClient,
            EmergencyIncidentMapper incidentMapper,
            BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate,
            EmergencyEventPublisher emergencyEventPublisher) {
        this(incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, emergencyEventPublisher, null);
    }

    public ResponseExecutorServiceImpl(
            EmergencyIncidentRepository incidentRepo, BlackboxEntryRepository blackboxRepo,
            DroneClientService droneClient, FlightClientService flightClient,
            HubClientService hubClient, TelemetryClientService telemetryClient,
            EmergencyIncidentMapper incidentMapper, BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate, EmergencyEventPublisher emergencyEventPublisher,
            AirspaceClientService airspaceClient) {
        this(incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                telemetryClient, incidentMapper, blackboxMapper, messagingTemplate,
                emergencyEventPublisher, airspaceClient, null);
    }

    @Autowired
    public ResponseExecutorServiceImpl(
            EmergencyIncidentRepository incidentRepo, BlackboxEntryRepository blackboxRepo,
            DroneClientService droneClient, FlightClientService flightClient,
            HubClientService hubClient, TelemetryClientService telemetryClient,
            EmergencyIncidentMapper incidentMapper, BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate,
            @Autowired(required = false) EmergencyEventPublisher emergencyEventPublisher,
            @Autowired(required = false) AirspaceClientService airspaceClient,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.incidentRepo = incidentRepo;
        this.blackboxRepo = blackboxRepo;
        this.droneClient = droneClient;
        this.flightClient = flightClient;
        this.hubClient = hubClient;
        this.telemetryClient = telemetryClient;
        this.incidentMapper = incidentMapper;
        this.blackboxMapper = blackboxMapper;
        this.messagingTemplate = messagingTemplate;
        this.emergencyEventPublisher = emergencyEventPublisher;
        this.airspaceClient = airspaceClient;
        this.transactionTemplate = transactionTemplate;
    }

    static void runWithPreloadedFlight(FlightSummaryVm flight, Runnable action) {
        FlightSummaryVm previous = PRELOADED_FLIGHT.get();
        if (flight != null) { PRELOADED_FLIGHT.set(flight); } else { PRELOADED_FLIGHT.remove(); }
        try { action.run(); } finally {
            if (previous != null) { PRELOADED_FLIGHT.set(previous); } else { PRELOADED_FLIGHT.remove(); }
        }
    }

    @Override
    public ValidationResult validateAction(EmergencyIncident incident, ResponseAction action) {
        return validateAction(incident, action, new ExecutionCache(PRELOADED_FLIGHT.get()));
    }

    private ValidationResult validateAction(EmergencyIncident incident, ResponseAction action, ExecutionCache cache) {
        if (action == null) {
            return new ValidationResult(false, "Action is null", ResponseAction.LAND);
        }

        return switch (action) {
            case RTH -> {
                if (incident.getFlightId() == null || incident.getFlightId().isBlank()) {
                    yield new ValidationResult(false, "No flight associated with incident", ResponseAction.LAND);
                }
                double battery = extractBatteryLevel(incident, cache);
                var flightOpt = cache.getFlight(incident.getFlightId());
                if (flightOpt.isEmpty() || flightOpt.get().departureHubId() == null) {
                    yield new ValidationResult(false, "Departure hub unknown for RTH", ResponseAction.LAND);
                }

                var hubOpt = cache.getHub(flightOpt.get().departureHubId());
                if (hubOpt.isEmpty() || hubOpt.get().latitude() == null || hubOpt.get().longitude() == null) {
                    yield new ValidationResult(false, "Hub location coordinates unavailable", ResponseAction.LAND);
                }

                hydrateIncidentCoordinatesIfMissing(incident, cache);
                if (incident.getLatitude() == null || incident.getLongitude() == null) {
                    yield new ValidationResult(false, "Current drone position unknown", ResponseAction.LAND);
                }

                double distanceMeters = calculateHaversineDistance(
                        incident.getLatitude(), incident.getLongitude(),
                        hubOpt.get().latitude(), hubOpt.get().longitude());

                FlightSummaryVm flight = flightOpt.get();
                if (incident.getGroundRiskBufferM() == null) {
                    incident.setGroundRiskBufferM(resolveGroundRiskBuffer(flight, incident));
                }

                double altM = incident.getAltitude() != null && incident.getAltitude() > 0.0
                        ? Math.max(40.0, incident.getAltitude())
                        : 50.0;
                double currentAltM = incident.getAltitude() != null && incident.getAltitude() > 0.0
                        ? incident.getAltitude()
                        : altM;
                DroneBriefVm cachedDrone = cache.getDrone(incident.getDroneId()).orElse(null);

                // Fail-fast on straight-line lower-bound energy before making airspace HTTP calls.
                double directBearingDeg = calculateBearing(
                        incident.getLatitude(), incident.getLongitude(),
                        hubOpt.get().latitude(), hubOpt.get().longitude());
                double directClimbM = Math.max(0.0, altM - currentAltM);
                PhysicsEnergyResult directEnergy = evaluatePhysicsEnergy(
                        incident, distanceMeters, directBearingDeg, directClimbM, battery, cachedDrone);
                if (!directEnergy.feasible()) {
                    incident.setDiversionEnergyMarginPct(directEnergy.marginPct());
                    log.warn("RTH physics energy validation failed: needed {}% battery, current is {}%",
                            directEnergy.requiredPct(), battery);
                    yield new ValidationResult(false,
                            "Insufficient battery for RTH (needed " + Math.round(directEnergy.requiredPct()) + "%, have "
                                    + Math.round(battery) + "%)",
                            ResponseAction.LAND);
                }

                List<AirspaceCheckPointClientVm> backtrackPts = buildBacktrackPoints(
                        flight.plannedRoute(),
                        incident.getLatitude(), incident.getLongitude(), altM,
                        hubOpt.get().latitude(), hubOpt.get().longitude());

                boolean backtrackAirspaceBlocked = false;
                if (backtrackPts.size() >= 2) {
                    boolean backtrackSafe = true;
                    boolean verified = false;
                    if (airspaceClient != null) {
                        Optional<AirspaceCheckPathResponseVm> btCheck = airspaceClient.checkPath(
                                new AirspaceCheckPathRequestVm(backtrackPts, 200.0));
                        if (btCheck != null && btCheck.isPresent()) {
                            verified = true;
                            backtrackSafe = btCheck.get().safe();
                        }
                    }
                    if (backtrackSafe) {
                        PhysicsEnergyResult btEnergy = evaluatePathPhysicsEnergy(
                                incident, backtrackPts, currentAltM, battery, cachedDrone);
                        if (verified) {
                            incident.setDiversionAirspaceVerified(true);
                        }
                        incident.setDiversionEnergyMarginPct(btEnergy.marginPct());
                        if (!btEnergy.feasible()) {
                            log.warn("Backtrack RTH energy validation failed: needed {}%, have {}%",
                                    btEnergy.requiredPct(), battery);
                            yield new ValidationResult(false,
                                    "Insufficient battery for backtrack RTH (needed "
                                            + Math.round(btEnergy.requiredPct()) + "%, have "
                                            + Math.round(battery) + "%)",
                                    ResponseAction.LAND);
                        }
                        attachRthRouteData(incident, "BACKTRACK", backtrackPts);
                        yield new ValidationResult(true, "RTH feasible via backtrack corridor",
                                ResponseAction.RTH);
                    }
                    backtrackAirspaceBlocked = true;
                }

                List<AirspaceCheckPointClientVm> directPts = buildTwoPhaseDirectPoints(
                        incident.getLatitude(), incident.getLongitude(), altM,
                        hubOpt.get().latitude(), hubOpt.get().longitude());
                if (airspaceClient != null) {
                    Optional<AirspaceCheckPathResponseVm> directCheck = airspaceClient.checkPath(
                            new AirspaceCheckPathRequestVm(directPts, 200.0));
                    if (directCheck != null && directCheck.isPresent()) {
                        if (!directCheck.get().safe()) {
                            incident.setDiversionAirspaceVerified(false);
                            log.warn("RTH {} path intersects restricted airspace for incident {}",
                                    backtrackAirspaceBlocked ? "backtrack and direct" : "direct",
                                    incident.getId());
                            yield new ValidationResult(false,
                                    "RTH path intersects restricted airspace",
                                    ResponseAction.DIVERT);
                        }
                        incident.setDiversionAirspaceVerified(true);
                    }
                }

                incident.setDiversionEnergyMarginPct(directEnergy.marginPct());
                attachRthRouteData(incident, "DIRECT", directPts);
                yield new ValidationResult(true, "RTH feasible", ResponseAction.RTH);
            }
            case DIVERT -> {
                double battery = extractBatteryLevel(incident, cache);
                hydrateIncidentCoordinatesIfMissing(incident, cache);
                if (incident.getLatitude() == null || incident.getLongitude() == null) {
                    yield new ValidationResult(false, "Position unknown for divert", ResponseAction.LAND);
                }
                List<HubLocationVm> activeHubs = cache.getActiveHubs();
                if (activeHubs == null || activeHubs.isEmpty()) {
                    yield new ValidationResult(false, "No active safe zones available", ResponseAction.LAND);
                }
                var outcome = evaluateDiversionCandidates(incident, activeHubs, battery, cache);
                if (outcome.selected() == null) {
                    yield new ValidationResult(false, outcome.failureReason(), ResponseAction.LAND);
                }
                cache.setSelectedDiversion(outcome.selected());
                incident.setDiversionHubId(outcome.selected().hub().id());
                incident.setDiversionAirspaceVerified(outcome.selected().airspaceVerified());
                incident.setDiversionEnergyMarginPct(outcome.selected().energy().marginPct());
                yield new ValidationResult(true, "Safe zone diversion feasible", ResponseAction.DIVERT);
            }
            case LAND, HOVER, DESCEND, CLIMB, ESTOP, NONE -> new ValidationResult(true, "Action safe", action);
        };
    }

    @Override
    public void executeResponse(EmergencyIncident incident, ResponseAction action, ResponseAction fallbackAction) {
        log.info("Executing failsafe response for incident {}: action={}", incident.getId(), action);

        ExecutionCache cache = new ExecutionCache(PRELOADED_FLIGHT.get());
        ValidationResult validation = validateAction(incident, action, cache);
        ResponseAction actionToExecute = action;

        if (!validation.safe()) {
            log.warn("Action {} not safe: {}. Evaluating fallback.", action, validation.reason());
            ResponseAction ultimateSafeAction = validation.recommendedAction() != null
                    ? validation.recommendedAction()
                    : ResponseAction.LAND;
            boolean insufficientBattery = validation.reason() != null
                    && validation.reason().toLowerCase(Locale.ROOT).contains("insufficient battery");
            if (insufficientBattery && fallbackAction != ResponseAction.DIVERT
                    && ultimateSafeAction == ResponseAction.LAND) {
                actionToExecute = ResponseAction.LAND;
            } else if (ultimateSafeAction == ResponseAction.DIVERT && fallbackAction == ResponseAction.LAND) {
                ValidationResult divertVal = validateAction(incident, ResponseAction.DIVERT, cache);
                actionToExecute = divertVal.safe() ? ResponseAction.DIVERT : ResponseAction.LAND;
            } else if (fallbackAction != null && fallbackAction != ResponseAction.NONE && fallbackAction != action) {
                ValidationResult fallbackVal = validateAction(incident, fallbackAction, cache);
                if (fallbackVal.safe()) {
                    actionToExecute = fallbackAction;
                } else if (ultimateSafeAction != action && ultimateSafeAction != fallbackAction
                        && ultimateSafeAction != ResponseAction.LAND) {
                    ValidationResult recVal = validateAction(incident, ultimateSafeAction, cache);
                    actionToExecute = recVal.safe() ? ultimateSafeAction : ResponseAction.LAND;
                } else {
                    actionToExecute = ResponseAction.LAND;
                }
            } else if (ultimateSafeAction != action && ultimateSafeAction != ResponseAction.LAND) {
                ValidationResult recVal = validateAction(incident, ultimateSafeAction, cache);
                actionToExecute = recVal.safe() ? ultimateSafeAction : ResponseAction.LAND;
            } else {
                actionToExecute = ultimateSafeAction;
            }
        }

        incident.setStatus(IncidentStatus.EXECUTING);
        incident.setResponseAction(actionToExecute);
        incident.setActionStartedAt(ZonedDateTime.now());
        appendTimeline(incident, "action_executing", Map.of("action", actionToExecute.name()));
        saveIncidentAndSyncVersion(incident);
        broadcastIncident(incident);

        Map<String, Object> extraParams = buildCommandParameters(incident, actionToExecute, cache);
        boolean dispatched;
        if (actionToExecute == ResponseAction.NONE) {
            dispatched = true;
        } else if (extraParams.isEmpty()) {
            dispatched = droneClient.sendEmergencyCommand(incident.getDroneId(), actionToExecute.name(),
                    incident.getFlightId(), incident.getId());
        } else {
            dispatched = droneClient.sendEmergencyCommand(incident.getDroneId(), actionToExecute.name(),
                    incident.getFlightId(), incident.getId(), extraParams);
        }

        if (!dispatched && emergencyEventPublisher != null && actionToExecute != ResponseAction.NONE) {
            emergencyEventPublisher.publishP0DroneCommand(incident, actionToExecute, extraParams);
        }

        recordEmergencyBlackbox(incident, actionToExecute, cache);

        incident.setActionCompletedAt(ZonedDateTime.now());
        incident.setActionSuccess(dispatched);
        if (!dispatched) {
            incident.setActionError("Failed to dispatch failsafe command to drone");
        }
        appendTimeline(incident, dispatched ? "command_dispatched" : "action_dispatch_failed",
                Map.of("action", actionToExecute.name()));
        saveIncidentAndSyncVersion(incident);
        broadcastIncident(incident);

        log.info("Failsafe action {} dispatched (success: {}) for incident {}", actionToExecute, dispatched,
                incident.getId());
    }

    private void saveIncidentAndSyncVersion(EmergencyIncident incident) {
        EmergencyIncident persisted = runInTransaction(() -> incidentRepo.save(incident));
        if (persisted != null && persisted != incident && persisted.getVersion() != null) {
            incident.setVersion(persisted.getVersion());
        }
    }

    @Override
    public void recordDelegatedConflictAudit(EmergencyIncident incident, ResponseAction executedAction) {
        ResponseAction recordedAction = executedAction != null ? executedAction : ResponseAction.NONE;
        ZonedDateTime now = ZonedDateTime.now();
        incident.setStatus(IncidentStatus.EXECUTING);
        incident.setResponseAction(recordedAction);
        incident.setActionStartedAt(now);
        incident.setActionCompletedAt(now);
        incident.setActionSuccess(true);
        appendTimeline(incident, "conflict_acas_maneuver_recorded", Map.of(
                "action", recordedAction.name(),
                "delegatedBy", "conflict-acas"));
        runInTransaction(() -> incidentRepo.save(incident));
        recordEmergencyBlackbox(incident, recordedAction, new ExecutionCache(null));
        broadcastIncident(incident);
        log.info("Recorded delegated ACAS maneuver {} and 10Hz blackbox audit for incident {} without duplicate C2 dispatch",
                recordedAction, incident.getId());
    }

    private void hydrateIncidentCoordinatesIfMissing(EmergencyIncident incident, ExecutionCache cache) {
        if (incident == null || (incident.getLatitude() != null && incident.getLongitude() != null)) {
            return;
        }
        if (telemetryClient != null && incident.getDroneId() != null && !incident.getDroneId().isBlank()) {
            try {
                cache.getLatestTelemetry(incident.getDroneId()).ifPresent(latest -> {
                    if (latest.latitude() != null && latest.longitude() != null) {
                        incident.setLatitude(latest.latitude());
                        incident.setLongitude(latest.longitude());
                        Double latestAlt = latest.getEffectiveAltitudeAgl();
                        if (incident.getAltitude() == null && latestAlt != null) {
                            incident.setAltitude(latestAlt);
                        }
                    }
                });
            } catch (Exception ex) {
                log.debug("Could not hydrate missing incident coordinates from telemetry for drone {}: {}",
                        incident.getDroneId(), ex.getMessage());
            }
        }
    }

    private double extractBatteryLevel(EmergencyIncident incident, ExecutionCache cache) {
        Map<String, Object> detectionData = incident != null ? incident.getDetectionData() : null;
        if (detectionData != null) {
            for (String key : List.of("batteryPercentage", "batteryPercent", "batteryLevel", "batteryPct")) {
                Object value = detectionData.get(key);
                if (value instanceof Number num) {
                    return num.doubleValue();
                }
                if (value instanceof String str) {
                    try {
                        return Double.parseDouble(str.trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        if (telemetryClient != null
                && incident != null
                && incident.getDroneId() != null
                && !incident.getDroneId().isBlank()) {
            try {
                Optional<TelemetryStreamVm> latest = cache.getLatestTelemetry(incident.getDroneId());
                if (latest.isPresent() && latest.get().batteryPercentage() != null) {
                    return latest.get().batteryPercentage();
                }
            } catch (Exception ex) {
                log.debug("Could not fetch telemetry battery for drone {}: {}",
                        incident.getDroneId(), ex.getMessage());
            }
        }
        return 50.0;
    }

    private Map<String, Object> buildCommandParameters(EmergencyIncident incident, ResponseAction action, ExecutionCache cache) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (action == ResponseAction.DIVERT && incident.getLatitude() != null && incident.getLongitude() != null) {
            DiversionSelection cachedSelection = cache.getSelectedDiversion();
            HubLocationVm targetHub = cachedSelection != null
                    && (incident.getDiversionHubId() == null || incident.getDiversionHubId().equals(cachedSelection.hub().id()))
                            ? cachedSelection.hub()
                            : findHubByIdFromActiveList(incident.getDiversionHubId(), cache);
            List<AirspaceCheckPointClientVm> verifiedDivertPts = (cachedSelection != null
                    && targetHub != null && targetHub.id().equals(cachedSelection.hub().id()))
                            ? cachedSelection.verifiedWaypoints()
                            : null;
            if (targetHub == null) {
                double battery = extractBatteryLevel(incident, cache);
                var selected = selectDiversionHub(incident, battery, cache);
                targetHub = selected != null ? selected.hub() : null;
                verifiedDivertPts = selected != null ? selected.verifiedWaypoints() : null;
                if (targetHub != null) {
                    cache.setSelectedDiversion(selected);
                    incident.setDiversionHubId(targetHub.id());
                    incident.setDiversionAirspaceVerified(selected.airspaceVerified());
                    incident.setDiversionEnergyMarginPct(selected.energy().marginPct());
                }
            }
            if (targetHub != null) {
                double alt = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
                params.put("targetHubId", targetHub.id());
                params.put("latitude", targetHub.latitude());
                params.put("longitude", targetHub.longitude());
                params.put("altitude", alt);
                List<AirspaceCheckPointClientVm> divertPts = (verifiedDivertPts != null && verifiedDivertPts.size() >= 2)
                        ? verifiedDivertPts
                        : buildTwoPhaseDirectPoints(
                                incident.getLatitude(), incident.getLongitude(), Math.max(alt, 40.0),
                                targetHub.latitude(), targetHub.longitude());
                params.put("waypoints", serializeWaypoints(divertPts));
            }
        } else if (action == ResponseAction.RTH && incident.getFlightId() != null && !incident.getFlightId().isBlank()) {
            cache.getFlight(incident.getFlightId()).ifPresent(flight -> {
                if (flight.departureHubId() != null) {
                    cache.getHub(flight.departureHubId()).ifPresent(hub -> {
                        if (hub.latitude() != null && hub.longitude() != null) {
                            params.put("targetHubId", hub.id());
                            params.put("latitude", hub.latitude());
                            params.put("longitude", hub.longitude());
                        }
                    });
                }
            });
            Map<String, Object> detectionData = incident.getDetectionData();
            if (detectionData != null
                    && detectionData.get("rthMode") instanceof String rthMode
                    && !rthMode.isBlank()
                    && detectionData.get("backtrackWaypoints") instanceof List<?> wps && wps.size() >= 2) {
                params.put("rthMode", rthMode);
                params.put("waypoints", wps);
            }
        } else if (action == ResponseAction.DESCEND) {
            double currentAlt = incident.getAltitude() != null ? incident.getAltitude() : 50.0;
            double targetAlt = currentAlt >= 45.0 ? currentAlt - 30.0 : Math.max(5.0, currentAlt - 5.0);
            params.put("targetAltitude", Math.min(currentAlt, targetAlt));
        } else if (action == ResponseAction.CLIMB) {
            double currentAlt = incident.getAltitude() != null ? incident.getAltitude() : 50.0;
            params.put("targetAltitude", Math.max(currentAlt, Math.min(120.0, currentAlt + 30.0)));
        }
        return params;
    }

    private void broadcastIncident(EmergencyIncident incident) {
        var vm = incidentMapper.toVm(incident);
        String droneId = incident.getDroneId();
        String flightId = incident.getFlightId();
        boolean playAlarm = incident.getSeverity() == EmergencySeverity.EMERGENCY
                || incident.getSeverity() == EmergencySeverity.CRITICAL;
        EmergencyNotificationVm notificationVm = new EmergencyNotificationVm(
                incident.getId(),
                incident.getIncidentNumber(),
                droneId,
                flightId,
                incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null,
                incident.getSeverity() != null ? incident.getSeverity().getValue() : null,
                incident.getStatus() != null ? incident.getStatus().getValue() : null,
                incident.getResponseAction() != null ? incident.getResponseAction().name() : null,
                playAlarm ? 1 : 50,
                playAlarm,
                false,
                incident.getConfirmationTimeoutAt(),
                incident.getId() != null ? "/emergency/incidents/" + incident.getId() : "/emergency",
                incident.getMessage(),
                ZonedDateTime.now());
        runAfterCommit(() -> {
            if (emergencyEventPublisher != null) {
                emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_CREATED, incident);
            }
            messagingTemplate.convertAndSend("/topic/emergency/incidents", vm);
            messagingTemplate.convertAndSend("/topic/emergency/notifications", notificationVm);
            if (droneId != null && !droneId.isBlank()) {
                messagingTemplate.convertAndSend("/topic/emergency/drone/" + droneId, vm);
            }
            if (flightId != null && !flightId.isBlank()) {
                messagingTemplate.convertAndSend("/topic/emergency/flight/" + flightId, vm);
            }
        });
    }

    // Preserve 10 Hz (100ms) blackbox recording fidelity per ICAO UTM Framework Ed. 4 p. 16.
    private static final long BLACKBOX_DEDUP_TOLERANCE_MS = 50L;

    private void recordEmergencyBlackbox(EmergencyIncident incident, ResponseAction action, ExecutionCache cache) {
        try {
            List<TelemetryStreamVm> windowSamples = fetchIncidentTelemetryWindow(incident, cache);
            if (!windowSamples.isEmpty()) {
                persistBackfilledBlackboxWindow(incident, action, windowSamples);
                return;
            }

            Optional<TelemetryStreamVm> latestTelemetry = cache.getLatestTelemetry(incident.getDroneId());
            BlackboxEntry entry = latestTelemetry.isPresent()
                    ? blackboxMapper.toEmergencyEntity(incident, action, latestTelemetry.get())
                    : blackboxMapper.toEmergencyEntity(incident, action);
            BlackboxEntry saved = runInTransaction(() -> blackboxRepo.save(entry));
            if (incident.getId() != null && saved != null) {
                var bbVm = blackboxMapper.toVm(saved);
                String incidentId = incident.getId();
                runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + incidentId, bbVm));
            }
        } catch (Exception e) {
            log.error("Failed to record emergency blackbox entry: {}", e.getMessage());
        }
    }

    private List<TelemetryStreamVm> fetchIncidentTelemetryWindow(EmergencyIncident incident, ExecutionCache cache) {
        if (telemetryClient == null || incident == null) {
            return List.of();
        }
        ZonedDateTime anchor = incident.getDetectedAt() != null ? incident.getDetectedAt() : ZonedDateTime.now();
        ZonedDateTime windowStart = anchor.minusMinutes(5);
        ZonedDateTime windowEnd = anchor.plusMinutes(2);

        String flightId = incident.getFlightId() != null && !incident.getFlightId().isBlank()
                ? incident.getFlightId().trim()
                : null;
        String droneId = incident.getDroneId() != null && !incident.getDroneId().isBlank()
                ? incident.getDroneId().trim()
                : null;

        List<TelemetryStreamVm> raw = List.of();
        if (flightId != null) {
            raw = telemetryClient.getFlightHistory(flightId, windowStart, windowEnd);
        }
        if ((raw == null || raw.isEmpty()) && droneId != null) {
            List<TelemetryStreamVm> droneRaw = telemetryClient.getDroneHistory(droneId, windowStart, windowEnd);
            if (droneRaw != null && !droneRaw.isEmpty()) {
                raw = droneRaw.stream()
                        .filter(s -> s != null && (flightId == null
                                || s.flightId() == null
                                || s.flightId().isBlank()
                                || flightId.equals(s.flightId().trim())))
                        .toList();
            }
        }
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }

        List<TelemetryStreamVm> validSorted = new ArrayList<>();
        for (TelemetryStreamVm s : raw) {
            if (s == null || s.timestamp() == null || s.latitude() == null || s.longitude() == null) {
                continue;
            }
            if (s.timestamp().isBefore(windowStart) || s.timestamp().isAfter(windowEnd)) {
                continue;
            }
            validSorted.add(s);
        }

        if (droneId != null) {
            cache.getLatestTelemetry(droneId).ifPresent(latest -> {
                if (latest.timestamp() != null
                        && latest.latitude() != null
                        && latest.longitude() != null
                        && !latest.timestamp().isBefore(windowStart)
                        && !latest.timestamp().isAfter(windowEnd)
                        && (flightId == null || latest.flightId() == null || latest.flightId().isBlank()
                                || flightId.equals(latest.flightId().trim()))) {
                    validSorted.add(latest);
                }
            });
        }

        validSorted.sort(Comparator.comparing(s -> s.timestamp().toInstant()));

        List<TelemetryStreamVm> deduped = new ArrayList<>();
        Long lastKeptMs = null;
        for (TelemetryStreamVm s : validSorted) {
            long tsMs = s.timestamp().toInstant().toEpochMilli();
            if (lastKeptMs == null || (tsMs - lastKeptMs) >= BLACKBOX_DEDUP_TOLERANCE_MS) {
                deduped.add(s);
                lastKeptMs = tsMs;
            }
        }
        return deduped;
    }

    private void persistBackfilledBlackboxWindow(EmergencyIncident incident, ResponseAction action, List<TelemetryStreamVm> samples) {
        BlackboxEntry latestSaved = runInTransaction(() -> {
            List<BlackboxEntry> existing = incident.getId() != null ? blackboxRepo.findByIncidentIdOrderByTimestampAsc(incident.getId()) : List.of();
            if (existing == null) { existing = List.of(); }
            long actionTargetEpochMs = ZonedDateTime.now().toInstant().toEpochMilli();
            int actionSampleIdx = findClosestSampleIndex(samples, actionTargetEpochMs);

            List<BlackboxEntry> validExisting = new ArrayList<>(existing.size());
            for (BlackboxEntry ex : existing) {
                if (ex != null && ex.getTimestamp() != null) {
                    validExisting.add(ex);
                }
            }
            int eSize = validExisting.size();
            long[] existingMs = new long[eSize];
            for (int k = 0; k < eSize; k++) {
                existingMs[k] = validExisting.get(k).getTimestamp().toInstant().toEpochMilli();
            }

            List<BlackboxEntry> toSave = new ArrayList<>(samples.size());
            int ei = 0;
            Long lastInsertedMs = null;
            for (int i = 0; i < samples.size(); i++) {
                TelemetryStreamVm sample = samples.get(i);
                long sampleMs = sample.timestamp().toInstant().toEpochMilli();
                ResponseAction sampleAction = (i == actionSampleIdx) ? action : null;

                while (ei < eSize && existingMs[ei] <= sampleMs - BLACKBOX_DEDUP_TOLERANCE_MS) {
                    ei++;
                }
                BlackboxEntry collidingExisting = (ei < eSize && existingMs[ei] < sampleMs + BLACKBOX_DEDUP_TOLERANCE_MS)
                        ? validExisting.get(ei)
                        : null;
                if (collidingExisting != null) {
                    if (sampleAction != null && (collidingExisting.getCommandExecuted() == null || collidingExisting.getCommandExecuted().isBlank())) {
                        collidingExisting.setCommandExecuted(sampleAction.name());
                        toSave.add(collidingExisting);
                    }
                    continue;
                }
                if (lastInsertedMs != null && (sampleMs - lastInsertedMs) < BLACKBOX_DEDUP_TOLERANCE_MS) {
                    continue;
                }
                BlackboxEntry mapped = blackboxMapper.toBackfillEntity(incident, sample, sampleAction);
                if (mapped != null) {
                    toSave.add(mapped);
                    lastInsertedMs = sampleMs;
                }
            }
            if (!toSave.isEmpty()) {
                List<BlackboxEntry> savedBatch = blackboxRepo.saveAll(toSave);
                return (savedBatch != null && !savedBatch.isEmpty()) ? savedBatch.getLast() : toSave.getLast();
            }
            return existing.isEmpty() ? null : existing.getLast();
        });
        if (incident.getId() != null && latestSaved != null) {
            var bbVm = blackboxMapper.toVm(latestSaved);
            String incidentId = incident.getId();
            if (bbVm != null) {
                runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + incidentId, bbVm));
            }
        }
    }

    private static int findClosestSampleIndex(List<TelemetryStreamVm> sortedSamples, long targetEpochMs) {
        int lo = 0;
        int hi = sortedSamples.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            long midMs = sortedSamples.get(mid).timestamp().toInstant().toEpochMilli();
            if (midMs < targetEpochMs) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        int bestIdx = lo;
        if (lo > 0) {
            long prevDelta = Math.abs(sortedSamples.get(lo - 1).timestamp().toInstant().toEpochMilli() - targetEpochMs);
            long curDelta = Math.abs(sortedSamples.get(lo).timestamp().toInstant().toEpochMilli() - targetEpochMs);
            if (prevDelta < curDelta) {
                bestIdx = lo - 1;
            }
        }
        return bestIdx;
    }

    private <T> T runInTransaction(Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> work.get()) : work.get();
    }

    private void runAfterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private record PhysicsEnergyResult(double requiredPct, double marginPct, boolean feasible) {
    }

    private record DiversionSelection(
            HubLocationVm hub,
            PhysicsEnergyResult energy,
            boolean airspaceVerified,
            List<AirspaceCheckPointClientVm> verifiedWaypoints) {
    }

    private record EvaluatedHubCandidate(
            HubLocationVm hub,
            double distanceMeters,
            double bearingDeg,
            PhysicsEnergyResult energy) {
    }

    private record DiversionOutcome(DiversionSelection selected, String failureReason) {
    }

    private DiversionSelection selectDiversionHub(EmergencyIncident incident, double batteryPct, ExecutionCache cache) {
        if (hubClient == null || incident.getLatitude() == null || incident.getLongitude() == null) {
            return null;
        }
        return evaluateDiversionCandidates(incident, cache.getActiveHubs(), batteryPct, cache).selected();
    }

    private DiversionOutcome evaluateDiversionCandidates(
            EmergencyIncident incident,
            List<HubLocationVm> rawHubs,
            double batteryPct,
            ExecutionCache cache) {
        if (rawHubs == null || rawHubs.isEmpty()) {
            return new DiversionOutcome(null, "No active safe zones available");
        }
        double curLat = incident.getLatitude();
        double curLon = incident.getLongitude();
        double altM = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
        double safeTransitAltM = Math.max(altM, 40.0);
        double currentAltM = incident.getAltitude() != null && incident.getAltitude() > 0.0 ? incident.getAltitude() : altM;
        double climbDeltaM = Math.max(0.0, safeTransitAltM - currentAltM);
        DroneBriefVm cachedDrone = cache.getDrone(incident.getDroneId()).orElse(null);

        List<EvaluatedHubCandidate> feasibleCandidates = new ArrayList<>();
        boolean hasCapacityEligible = false;
        boolean failedBattery = false;
        for (HubLocationVm h : rawHubs) {
            if (h == null || h.latitude() == null || h.longitude() == null) {
                continue;
            }
            if (h.status() != null && !"active".equalsIgnoreCase(h.status())) {
                continue;
            }
            if (h.maxSimultaneousDrones() != null && h.occupiedDrones() != null
                    && h.occupiedDrones() >= h.maxSimultaneousDrones()) {
                continue;
            }
            hasCapacityEligible = true;
            double distM = calculateHaversineDistance(curLat, curLon, h.latitude(), h.longitude());
            double bearingDeg = calculateBearing(curLat, curLon, h.latitude(), h.longitude());
            PhysicsEnergyResult energy = evaluatePhysicsEnergy(incident, distM, bearingDeg, climbDeltaM, batteryPct, cachedDrone);
            if (!energy.feasible()) {
                failedBattery = true;
                continue;
            }
            feasibleCandidates.add(new EvaluatedHubCandidate(h, distM, bearingDeg, energy));
        }

        if (!hasCapacityEligible) {
            return new DiversionOutcome(null, "No active safe zone with available capacity");
        }
        if (feasibleCandidates.isEmpty()) {
            return new DiversionOutcome(null, failedBattery ? "Insufficient battery to divert to reachable hub" : "No safe zone available");
        }

        feasibleCandidates.sort(Comparator
                .comparingInt((EvaluatedHubCandidate c) -> Boolean.TRUE.equals(c.hub().emiHazardPresent()) ? 1 : 0)
                .thenComparingInt(c -> Boolean.FALSE.equals(c.hub().geometryCompliant()) ? 1 : 0)
                .thenComparingDouble(c -> c.energy().requiredPct())
                .thenComparingDouble(EvaluatedHubCandidate::distanceMeters));

        boolean sawAirspaceBlockedFeasible = false;
        for (EvaluatedHubCandidate candidate : feasibleCandidates) {
            List<AirspaceCheckPointClientVm> descentPath = buildTwoPhaseDirectPoints(
                    curLat, curLon, safeTransitAltM,
                    candidate.hub().latitude(), candidate.hub().longitude());
            boolean verified = false;
            if (airspaceClient != null) {
                Optional<AirspaceCheckPathResponseVm> checkRes = airspaceClient.checkPath(
                        new AirspaceCheckPathRequestVm(descentPath, 200.0));
                if (checkRes != null && checkRes.isPresent()) {
                    if (!checkRes.get().safe()) {
                        log.info("Skipping diversion hub {} due to airspace path violation", candidate.hub().id());
                        sawAirspaceBlockedFeasible = true;
                        continue;
                    }
                    verified = true;
                }
            }
            return new DiversionOutcome(
                    new DiversionSelection(candidate.hub(), candidate.energy(), verified, descentPath),
                    null);
        }
        String reason = sawAirspaceBlockedFeasible
                ? "No airspace-clear active safe zone available"
                : "No safe zone available";
        return new DiversionOutcome(null, reason);
    }

    private HubLocationVm findHubByIdFromActiveList(String hubId, ExecutionCache cache) {
        if (hubClient == null || hubId == null || hubId.isBlank()) {
            return null;
        }
        List<HubLocationVm> hubs = cache.getActiveHubs();
        if (hubs == null || hubs.isEmpty()) {
            return null;
        }
        return hubs.stream()
                .filter(h -> h != null && hubId.equals(h.id()) && h.latitude() != null && h.longitude() != null)
                .findFirst()
                .orElse(null);
    }

    private List<AirspaceCheckPointClientVm> buildBacktrackPoints(
            com.utm.emergency.viewmodel.client.GeoJsonLineStringClientVm plannedRoute,
            double curLat,
            double curLon,
            double altM,
            double hubLat,
            double hubLon) {
        if (plannedRoute == null || plannedRoute.coordinates() == null || plannedRoute.coordinates().size() < 3) {
            return List.of();
        }
        List<List<Double>> coords = plannedRoute.coordinates();
        List<Double> origin = coords.getFirst();
        if (origin == null || origin.size() < 2 || origin.get(0) == null || origin.get(1) == null
                || calculateHaversineDistance(hubLat, hubLon, origin.get(1), origin.get(0)) > 50.0) {
            return List.of();
        }

        int bestSegIdx = -1;
        double bestCrossSq = Double.MAX_VALUE;
        double cosLat = Math.max(1e-6, Math.cos(Math.toRadians(curLat)));
        double lonScale = 111320.0 * cosLat;
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> a = coords.get(i);
            List<Double> b = coords.get(i + 1);
            if (a == null || b == null || a.size() < 2 || b.size() < 2
                    || a.get(0) == null || a.get(1) == null || b.get(0) == null || b.get(1) == null) {
                continue;
            }
            double ax = (a.get(0) - curLon) * lonScale;
            double ay = (a.get(1) - curLat) * 111320.0;
            double bx = (b.get(0) - curLon) * lonScale;
            double by = (b.get(1) - curLat) * 111320.0;
            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;
            if (lenSq <= 4.0) {
                continue;
            }
            double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));
            double px = ax + t * dx;
            double py = ay + t * dy;
            double crossSq = px * px + py * py;
            if (crossSq < bestCrossSq) {
                bestCrossSq = crossSq;
                bestSegIdx = i;
            }
        }

        List<AirspaceCheckPointClientVm> points = new ArrayList<>();
        points.add(new AirspaceCheckPointClientVm(curLat, curLon, altM));
        double horizToHub = calculateHaversineDistance(curLat, curLon, hubLat, hubLon);
        if (horizToHub > 15.0) {
            int maxPassedIdx = bestSegIdx >= 0 ? bestSegIdx : coords.size() - 2;
            for (int i = maxPassedIdx; i >= 1; i--) {
                List<Double> c = coords.get(i);
                if (c == null || c.size() < 2 || c.get(0) == null || c.get(1) == null) {
                    continue;
                }
                double wpLat = c.get(1);
                double wpLon = c.get(0);
                double distFromCur = calculateHaversineDistance(curLat, curLon, wpLat, wpLon);
                double distFromHub = calculateHaversineDistance(wpLat, wpLon, hubLat, hubLon);
                AirspaceCheckPointClientVm prev = points.getLast();
                if (distFromCur > 5.0 && distFromHub > 25.0
                        && calculateHaversineDistance(prev.lat(), prev.lon(), wpLat, wpLon) > 5.0) {
                    double rawAlt = (c.size() >= 3 && c.get(2) != null && c.get(2) > TAKEOFF_SAFE_CLEARANCE_M)
                            ? c.get(2)
                            : altM;
                    points.add(new AirspaceCheckPointClientVm(wpLat, wpLon, Math.max(altM, rawAlt)));
                }
            }
        }
        appendTwoPhasePadLandingPoints(points, hubLat, hubLon, true);
        return points.size() >= 2 ? points : List.of();
    }

    private List<AirspaceCheckPointClientVm> buildTwoPhaseDirectPoints(
            double curLat,
            double curLon,
            double safeAlt,
            double destLat,
            double destLon) {
        List<AirspaceCheckPointClientVm> points = new ArrayList<>(4);
        points.add(new AirspaceCheckPointClientVm(curLat, curLon, safeAlt));
        appendTwoPhasePadLandingPoints(points, destLat, destLon, false);
        return points;
    }

    private void appendTwoPhasePadLandingPoints(
            List<AirspaceCheckPointClientVm> points,
            double padLat,
            double padLon,
            boolean followPlannedSlant) {
        AirspaceCheckPointClientVm last = points.getLast();
        double approachAlt = last.alt() != null ? last.alt() : 50.0;
        double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, approachAlt);
        double horizM = calculateHaversineDistance(last.lat(), last.lon(), padLat, padLon);
        if (horizM >= MIN_SLANT_LEG_DISTANCE_M && approachAlt > hSafe + 0.5) {
            double desiredSlantM = (approachAlt - hSafe) / SLANT_CLIMB_GRADIENT;
            if (horizM > desiredSlantM + 5.0) {
                double frac = desiredSlantM / horizM;
                double todLat = padLat + frac * (last.lat() - padLat);
                double todLon = padLon + frac * (last.lon() - padLon);
                if (calculateHaversineDistance(last.lat(), last.lon(), todLat, todLon) > 2.0) {
                    points.add(new AirspaceCheckPointClientVm(todLat, todLon, approachAlt));
                }
            }
        } else if (horizM > 2.0) {
            points.add(new AirspaceCheckPointClientVm(padLat, padLon, approachAlt));
        }
        points.add(new AirspaceCheckPointClientVm(padLat, padLon, hSafe));
        points.add(new AirspaceCheckPointClientVm(padLat, padLon, 0.0));
    }

    private static List<Map<String, Object>> serializeWaypoints(List<AirspaceCheckPointClientVm> pts) {
        List<Map<String, Object>> serialized = new ArrayList<>(pts.size());
        for (AirspaceCheckPointClientVm pt : pts) {
            serialized.add(Map.of("lat", pt.lat(), "lon", pt.lon(), "alt", pt.alt()));
        }
        return serialized;
    }

    private static void attachRthRouteData(
            EmergencyIncident incident,
            String rthMode,
            List<AirspaceCheckPointClientVm> routePts) {
        Map<String, Object> data = incident.getDetectionData() != null
                ? new LinkedHashMap<>(incident.getDetectionData())
                : new LinkedHashMap<>();
        data.put("rthMode", rthMode);
        data.put("backtrackWaypoints", serializeWaypoints(routePts));
        incident.setDetectionData(data);
    }

    private PhysicsEnergyResult evaluatePathPhysicsEnergy(
            EmergencyIncident incident,
            List<AirspaceCheckPointClientVm> points,
            double startAltM,
            double batteryPct,
            DroneBriefVm drone) {
        double capacityWh = positiveOrDefault(drone != null ? drone.batteryCapacityWh() : null, DEFAULT_BATTERY_CAPACITY_WH);
        double healthPct = positiveOrDefault(drone != null ? drone.batteryHealthPct() : null, DEFAULT_BATTERY_HEALTH_PCT);
        double hoverPowerW = positiveOrDefault(drone != null ? drone.hoverPowerW() : null, DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(drone != null ? drone.cruisePowerW() : null, DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(drone != null ? drone.cruiseSpeedMs() : null, DEFAULT_CRUISE_SPEED_MS);
        double windToleranceMs = positiveOrDefault(drone != null ? drone.windToleranceMs() : null, DEFAULT_WIND_TOLERANCE_MS);

        double windSpeedMs = extractNumericFromData(incident.getDetectionData(), "windSpeedMs", "windSpeed");
        Double windDirDeg = extractOptionalNumericFromData(incident.getDetectionData(), "windDirectionDeg", "windDirDeg", "windDirection");

        double totalCruiseWh = 0.0;
        double totalClimbM = 0.0;
        double prevAlt = startAltM;
        if (!points.isEmpty() && points.getFirst().alt() != null) {
            totalClimbM += Math.max(0.0, points.getFirst().alt() - prevAlt);
            prevAlt = points.getFirst().alt();
        }
        for (int i = 0; i < points.size() - 1; i++) {
            AirspaceCheckPointClientVm a = points.get(i);
            AirspaceCheckPointClientVm b = points.get(i + 1);
            double legDistM = calculateHaversineDistance(a.lat(), a.lon(), b.lat(), b.lon());
            if (legDistM > 0.5) {
                double bearing = calculateBearing(a.lat(), a.lon(), b.lat(), b.lon());
                double legWh = computeLegCruiseEnergyWh(
                        legDistM, bearing, cruisePowerW, cruiseSpeedMs, windSpeedMs, windDirDeg, windToleranceMs);
                if (Double.isInfinite(legWh)) {
                    return new PhysicsEnergyResult(100.0, Math.round((batteryPct - 100.0) * 10.0) / 10.0, false);
                }
                totalCruiseWh += legWh;
            }
            double nextAlt = b.alt() != null ? b.alt() : prevAlt;
            totalClimbM += Math.max(0.0, nextAlt - prevAlt);
            prevAlt = nextAlt;
        }
        return finalizeEnergyResult(totalCruiseWh, totalClimbM, hoverPowerW, capacityWh, healthPct, batteryPct);
    }

    private PhysicsEnergyResult evaluatePhysicsEnergy(
            EmergencyIncident incident,
            double distanceMeters,
            Double pathBearingDeg,
            double climbDeltaM,
            double batteryPct,
            DroneBriefVm drone) {
        double capacityWh = positiveOrDefault(drone != null ? drone.batteryCapacityWh() : null, DEFAULT_BATTERY_CAPACITY_WH);
        double healthPct = positiveOrDefault(drone != null ? drone.batteryHealthPct() : null, DEFAULT_BATTERY_HEALTH_PCT);
        double hoverPowerW = positiveOrDefault(drone != null ? drone.hoverPowerW() : null, DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(drone != null ? drone.cruisePowerW() : null, DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(drone != null ? drone.cruiseSpeedMs() : null, DEFAULT_CRUISE_SPEED_MS);
        double windToleranceMs = positiveOrDefault(drone != null ? drone.windToleranceMs() : null, DEFAULT_WIND_TOLERANCE_MS);

        double windSpeedMs = extractNumericFromData(incident.getDetectionData(), "windSpeedMs", "windSpeed");
        Double windDirDeg = extractOptionalNumericFromData(incident.getDetectionData(), "windDirectionDeg", "windDirDeg", "windDirection");

        double cruiseWh = computeLegCruiseEnergyWh(
                Math.max(0.0, distanceMeters), pathBearingDeg, cruisePowerW, cruiseSpeedMs,
                windSpeedMs, windDirDeg, windToleranceMs);
        if (Double.isInfinite(cruiseWh)) {
            return new PhysicsEnergyResult(100.0, Math.round((batteryPct - 100.0) * 10.0) / 10.0, false);
        }
        return finalizeEnergyResult(cruiseWh, Math.max(0.0, climbDeltaM), hoverPowerW, capacityWh, healthPct, batteryPct);
    }

    private static double computeLegCruiseEnergyWh(
            double distanceMeters,
            Double pathBearingDeg,
            double cruisePowerW,
            double cruiseSpeedMs,
            double windSpeedMs,
            Double windDirDeg,
            double windToleranceMs) {
        if (distanceMeters <= 0.0) {
            return 0.0;
        }
        if (windSpeedMs > 0.0 && windDirDeg != null && pathBearingDeg != null) {
            // Wind-triangle ground speed: windDirDeg is meteorological FROM direction.
            double relRad = Math.toRadians(windDirDeg - pathBearingDeg);
            double vHead = windSpeedMs * Math.cos(relRad);
            double vCross = windSpeedMs * Math.sin(relRad);
            double crabSq = (cruiseSpeedMs * cruiseSpeedMs) - (vCross * vCross);
            if (crabSq <= 0.0) {
                return Double.POSITIVE_INFINITY;
            }
            double groundSpeedMs = Math.sqrt(crabSq) - vHead;
            if (groundSpeedMs <= 1.0) {
                return Double.POSITIVE_INFINITY;
            }
            double aeroFactor = 1.0 + 0.10 * (Math.abs(vCross) / Math.max(1.0, windToleranceMs));
            return cruisePowerW * ((distanceMeters / groundSpeedMs) / 3600.0) * aeroFactor;
        }
        double windFactor = 1.0 + WIND_DRAG_COEFFICIENT * (Math.max(0.0, windSpeedMs) / windToleranceMs);
        return cruisePowerW * ((distanceMeters / cruiseSpeedMs) / 3600.0) * windFactor;
    }

    private static PhysicsEnergyResult finalizeEnergyResult(
            double cruiseWh,
            double positiveClimbM,
            double hoverPowerW,
            double capacityWh,
            double healthPct,
            double batteryPct) {
        double hoverWh = hoverPowerW * (LANDING_HOVER_SECONDS / 3600.0);
        double climbPowerW = hoverPowerW * CLIMB_POWER_MULTIPLIER;
        double climbWh = positiveClimbM > 0.0 ? (climbPowerW * (positiveClimbM / CLIMB_SPEED_MPS) / 3600.0) : 0.0;
        double totalRequiredWh = cruiseWh + hoverWh + climbWh;

        double effectiveCapacityWh = Math.max(1.0, capacityWh * (healthPct / 100.0));
        double requiredPct = ((totalRequiredWh / effectiveCapacityWh) * 100.0) + RESERVE_BATTERY_PCT;
        double roundedRequiredPct = Math.round(requiredPct * 10.0) / 10.0;
        double marginPct = Math.round((batteryPct - roundedRequiredPct) * 10.0) / 10.0;
        return new PhysicsEnergyResult(roundedRequiredPct, marginPct, batteryPct >= roundedRequiredPct);
    }

    private static double positiveOrDefault(Double value, double fallback) {
        return value != null && value > 0.0 ? value : fallback;
    }

    private static double extractNumericFromData(Map<String, Object> data, String... keys) {
        Double parsed = extractOptionalNumericFromData(data, keys);
        return parsed != null ? parsed : 0.0;
    }

    private static Double extractOptionalNumericFromData(Map<String, Object> data, String... keys) {
        if (data == null || data.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            Object val = data.get(key);
            if (val instanceof Number num) {
                return num.doubleValue();
            }
            if (val instanceof String str && !str.isBlank()) {
                try {
                    return Double.parseDouble(str.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private static double calculateBearing(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    private static double resolveGroundRiskBuffer(FlightSummaryVm flight, EmergencyIncident incident) {
        if (flight != null && flight.groundRiskBufferM() != null && flight.groundRiskBufferM() > 0.0) {
            return flight.groundRiskBufferM();
        }
        double alt = incident.getAltitude() != null ? incident.getAltitude() : 0.0;
        return alt > 0.0 ? Math.max(15.0, alt) : 15.0;
    }

    private double calculateHaversineDistance(double lat1, double lon1, double lat2, double lon2) {
        final int R = 6371000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }

    private void appendTimeline(EmergencyIncident incident, String event, Map<String, Object> data) {
        List<IncidentTimelineEntry> timeline = incident.getTimeline() != null
                ? new ArrayList<>(incident.getTimeline())
                : new ArrayList<>();
        timeline.add(new IncidentTimelineEntry(ZonedDateTime.now().toString(), event, data));
        incident.setTimeline(timeline);
    }

    private final class ExecutionCache {
        private final Map<String, Optional<FlightSummaryVm>> flights = new HashMap<>();
        private final Map<String, Optional<HubLocationVm>> hubs = new HashMap<>();
        private final Map<String, Optional<DroneBriefVm>> drones = new HashMap<>();
        private final Map<String, Optional<TelemetryStreamVm>> latestTelemetry = new HashMap<>();
        private List<HubLocationVm> activeHubs;
        private boolean activeHubsLoaded;
        private DiversionSelection selectedDiversion;

        ExecutionCache(FlightSummaryVm preloadedFlight) {
            if (preloadedFlight != null && preloadedFlight.id() != null && !preloadedFlight.id().isBlank()) {
                flights.put(preloadedFlight.id(), Optional.of(preloadedFlight));
            }
        }

        DiversionSelection getSelectedDiversion() {
            return selectedDiversion;
        }

        void setSelectedDiversion(DiversionSelection selectedDiversion) {
            this.selectedDiversion = selectedDiversion;
        }

        Optional<FlightSummaryVm> getFlight(String flightId) {
            if (flightClient == null || flightId == null || flightId.isBlank()) { return Optional.empty(); }
            return flights.computeIfAbsent(flightId, id -> {
                Optional<FlightSummaryVm> res = flightClient.getFlightById(id);
                return res != null ? res : Optional.empty();
            });
        }

        Optional<HubLocationVm> getHub(String hubId) {
            if (hubClient == null || hubId == null || hubId.isBlank()) { return Optional.empty(); }
            return hubs.computeIfAbsent(hubId, id -> {
                if (activeHubsLoaded && activeHubs != null) {
                    for (HubLocationVm h : activeHubs) {
                        if (h != null && id.equals(h.id())) { return Optional.of(h); }
                    }
                }
                Optional<HubLocationVm> res = hubClient.getHubById(id);
                return res != null ? res : Optional.empty();
            });
        }

        List<HubLocationVm> getActiveHubs() {
            if (!activeHubsLoaded) {
                activeHubsLoaded = true;
                activeHubs = hubClient != null ? hubClient.getActiveHubs() : List.of();
            }
            return activeHubs;
        }

        Optional<DroneBriefVm> getDrone(String droneId) {
            if (droneClient == null || droneId == null || droneId.isBlank()) { return Optional.empty(); }
            return drones.computeIfAbsent(droneId, id -> {
                Optional<DroneBriefVm> res = droneClient.getDroneById(id);
                return res != null ? res : Optional.empty();
            });
        }

        Optional<TelemetryStreamVm> getLatestTelemetry(String droneId) {
            if (telemetryClient == null || droneId == null || droneId.isBlank()) { return Optional.empty(); }
            return latestTelemetry.computeIfAbsent(droneId, id -> {
                Optional<TelemetryStreamVm> res = telemetryClient.getLatestByDroneId(id);
                return res != null ? res : Optional.empty();
            });
        }
    }
}
