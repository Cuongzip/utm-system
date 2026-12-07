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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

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
    private static final double CLIMB_SURCHARGE_FRACTION = 0.15;
    private static final double WIND_DRAG_COEFFICIENT = 0.25;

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
    private final AirspaceClientService airspaceClient;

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

    @Autowired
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
            @Autowired(required = false) EmergencyEventPublisher emergencyEventPublisher,
            @Autowired(required = false) AirspaceClientService airspaceClient) {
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
    }

    @Override
    public ValidationResult validateAction(EmergencyIncident incident, ResponseAction action) {
        if (action == null) {
            return new ValidationResult(false, "Action is null", ResponseAction.LAND);
        }

        double battery = extractBatteryLevel(incident);

        return switch (action) {
            case RTH -> {
                if (incident.getFlightId() == null || incident.getFlightId().isBlank()) {
                    yield new ValidationResult(false, "No flight associated with incident", ResponseAction.LAND);
                }
                var flightOpt = flightClient.getFlightById(incident.getFlightId());
                if (flightOpt.isEmpty() || flightOpt.get().departureHubId() == null) {
                    yield new ValidationResult(false, "Departure hub unknown for RTH", ResponseAction.LAND);
                }

                var hubOpt = hubClient.getHubById(flightOpt.get().departureHubId());
                if (hubOpt.isEmpty() || hubOpt.get().latitude() == null || hubOpt.get().longitude() == null) {
                    yield new ValidationResult(false, "Hub location coordinates unavailable", ResponseAction.LAND);
                }

                hydrateIncidentCoordinatesIfMissing(incident);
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

                if (airspaceClient != null) {
                    double altM = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
                    var straightReq = new AirspaceCheckPathRequestVm(
                            List.of(
                                    new AirspaceCheckPointClientVm(incident.getLatitude(), incident.getLongitude(), altM),
                                    new AirspaceCheckPointClientVm(hubOpt.get().latitude(), hubOpt.get().longitude(), altM)),
                            200.0);
                    Optional<AirspaceCheckPathResponseVm> straightCheck = airspaceClient.checkPath(straightReq);
                    if (straightCheck != null && straightCheck.isPresent()) {
                        if (!straightCheck.get().safe()) {
                            List<AirspaceCheckPointClientVm> backtrackPts = buildBacktrackPoints(
                                    flight.plannedRoute(),
                                    incident.getLatitude(), incident.getLongitude(), altM,
                                    hubOpt.get().latitude(), hubOpt.get().longitude());
                            if (backtrackPts.size() >= 2) {
                                Optional<AirspaceCheckPathResponseVm> btCheck = airspaceClient.checkPath(
                                        new AirspaceCheckPathRequestVm(backtrackPts, 200.0));
                                if (btCheck != null && btCheck.isPresent() && btCheck.get().safe()) {
                                    double btDistM = calculatePathDistanceMeters(backtrackPts);
                                    PhysicsEnergyResult btEnergy = evaluatePhysicsEnergy(incident, btDistM, battery);
                                    incident.setDiversionAirspaceVerified(true);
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
                                    attachRthBacktrackData(incident, backtrackPts);
                                    yield new ValidationResult(true, "RTH feasible via backtrack corridor",
                                            ResponseAction.RTH);
                                }
                            }
                            incident.setDiversionAirspaceVerified(false);
                            log.warn("RTH straight and backtrack paths intersect restricted airspace for incident {}",
                                    incident.getId());
                            yield new ValidationResult(false,
                                    "RTH path intersects restricted airspace",
                                    ResponseAction.DIVERT);
                        }
                        incident.setDiversionAirspaceVerified(true);
                    }
                }

                PhysicsEnergyResult energy = evaluatePhysicsEnergy(incident, distanceMeters, battery);
                incident.setDiversionEnergyMarginPct(energy.marginPct());
                if (!energy.feasible()) {
                    log.warn("RTH physics energy validation failed: needed {}% battery, current is {}%",
                            energy.requiredPct(), battery);
                    yield new ValidationResult(false,
                            "Insufficient battery for RTH (needed " + Math.round(energy.requiredPct()) + "%, have "
                                    + Math.round(battery) + "%)",
                            ResponseAction.LAND);
                }
                yield new ValidationResult(true, "RTH feasible", ResponseAction.RTH);
            }
            case DIVERT -> {
                hydrateIncidentCoordinatesIfMissing(incident);
                if (incident.getLatitude() == null || incident.getLongitude() == null) {
                    yield new ValidationResult(false, "Position unknown for divert", ResponseAction.LAND);
                }
                List<HubLocationVm> activeHubs = hubClient.getActiveHubs();
                if (activeHubs == null || activeHubs.isEmpty()) {
                    yield new ValidationResult(false, "No active safe zones available", ResponseAction.LAND);
                }
                var outcome = evaluateDiversionCandidates(incident, activeHubs, battery);
                if (outcome.selected() == null) {
                    yield new ValidationResult(false, outcome.failureReason(), ResponseAction.LAND);
                }
                incident.setDiversionHubId(outcome.selected().hub().id());
                incident.setDiversionAirspaceVerified(outcome.selected().airspaceVerified());
                incident.setDiversionEnergyMarginPct(outcome.selected().energy().marginPct());
                yield new ValidationResult(true, "Safe zone diversion feasible", ResponseAction.DIVERT);
            }
            case LAND, HOVER, DESCEND, CLIMB, ESTOP, NONE -> new ValidationResult(true, "Action safe", action);
        };
    }

    @Override
    @Transactional
    public void executeResponse(EmergencyIncident incident, ResponseAction action, ResponseAction fallbackAction) {
        log.info("Executing failsafe response for incident {}: action={}", incident.getId(), action);

        ValidationResult validation = validateAction(incident, action);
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
                ValidationResult divertVal = validateAction(incident, ResponseAction.DIVERT);
                actionToExecute = divertVal.safe() ? ResponseAction.DIVERT : ResponseAction.LAND;
            } else if (fallbackAction != null && fallbackAction != ResponseAction.NONE && fallbackAction != action) {
                ValidationResult fallbackVal = validateAction(incident, fallbackAction);
                if (fallbackVal.safe()) {
                    actionToExecute = fallbackAction;
                } else if (ultimateSafeAction != action && ultimateSafeAction != fallbackAction
                        && ultimateSafeAction != ResponseAction.LAND) {
                    ValidationResult recVal = validateAction(incident, ultimateSafeAction);
                    actionToExecute = recVal.safe() ? ultimateSafeAction : ResponseAction.LAND;
                } else {
                    actionToExecute = ResponseAction.LAND;
                }
            } else if (ultimateSafeAction != action && ultimateSafeAction != ResponseAction.LAND) {
                ValidationResult recVal = validateAction(incident, ultimateSafeAction);
                actionToExecute = recVal.safe() ? ultimateSafeAction : ResponseAction.LAND;
            } else {
                actionToExecute = ultimateSafeAction;
            }
        }

        incident.setStatus(IncidentStatus.EXECUTING);
        incident.setResponseAction(actionToExecute);
        incident.setActionStartedAt(ZonedDateTime.now());
        appendTimeline(incident, "action_executing", Map.of("action", actionToExecute.name()));
        incidentRepo.save(incident);
        broadcastIncident(incident);

        Map<String, Object> extraParams = buildCommandParameters(incident, actionToExecute);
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

        recordEmergencyBlackbox(incident, actionToExecute);

        incident.setActionCompletedAt(ZonedDateTime.now());
        incident.setActionSuccess(dispatched);
        if (!dispatched) {
            incident.setActionError("Failed to dispatch failsafe command to drone");
        }
        appendTimeline(incident, dispatched ? "command_dispatched" : "action_dispatch_failed",
                Map.of("action", actionToExecute.name()));
        incidentRepo.save(incident);
        broadcastIncident(incident);

        log.info("Failsafe action {} dispatched (success: {}) for incident {}", actionToExecute, dispatched,
                incident.getId());
    }

    @Override
    @Transactional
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
        incidentRepo.save(incident);
        recordEmergencyBlackbox(incident, recordedAction);
        broadcastIncident(incident);
        log.info("Recorded delegated ACAS maneuver {} and 10Hz blackbox audit for incident {} without duplicate C2 dispatch",
                recordedAction, incident.getId());
    }

    private void hydrateIncidentCoordinatesIfMissing(EmergencyIncident incident) {
        if (incident == null || (incident.getLatitude() != null && incident.getLongitude() != null)) {
            return;
        }
        if (telemetryClient != null && incident.getDroneId() != null && !incident.getDroneId().isBlank()) {
            try {
                telemetryClient.getLatestByDroneId(incident.getDroneId()).ifPresent(latest -> {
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

    private double extractBatteryLevel(EmergencyIncident incident) {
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
                Optional<TelemetryStreamVm> latest = telemetryClient.getLatestByDroneId(incident.getDroneId());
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

    private Map<String, Object> buildCommandParameters(EmergencyIncident incident, ResponseAction action) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (action == ResponseAction.DIVERT && incident.getLatitude() != null && incident.getLongitude() != null) {
            HubLocationVm preselected = findHubByIdFromActiveList(incident.getDiversionHubId());
            if (preselected != null) {
                params.put("targetHubId", preselected.id());
                params.put("latitude", preselected.latitude());
                params.put("longitude", preselected.longitude());
                params.put("altitude",
                        incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0);
            } else {
                double battery = extractBatteryLevel(incident);
                var selected = selectDiversionHub(incident, battery);
                HubLocationVm nearest = selected != null ? selected.hub() : null;
                if (nearest != null) {
                    incident.setDiversionHubId(nearest.id());
                    incident.setDiversionAirspaceVerified(selected.airspaceVerified());
                    incident.setDiversionEnergyMarginPct(selected.energy().marginPct());
                    params.put("targetHubId", nearest.id());
                    params.put("latitude", nearest.latitude());
                    params.put("longitude", nearest.longitude());
                    params.put("altitude",
                            incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0);
                }
            }
        } else if (action == ResponseAction.RTH && incident.getFlightId() != null && !incident.getFlightId().isBlank()) {
            flightClient.getFlightById(incident.getFlightId()).ifPresent(flight -> {
                if (flight.departureHubId() != null) {
                    hubClient.getHubById(flight.departureHubId()).ifPresent(hub -> {
                        if (hub.latitude() != null && hub.longitude() != null) {
                            params.put("targetHubId", hub.id());
                            params.put("latitude", hub.latitude());
                            params.put("longitude", hub.longitude());
                        }
                    });
                }
            });
            Map<String, Object> detectionData = incident.getDetectionData();
            if (detectionData != null && "BACKTRACK".equals(detectionData.get("rthMode"))
                    && detectionData.get("backtrackWaypoints") instanceof List<?> wps && wps.size() >= 2) {
                params.put("rthMode", "BACKTRACK");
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

    private static final long BLACKBOX_DEDUP_TOLERANCE_MS = 500L;

    private void recordEmergencyBlackbox(EmergencyIncident incident, ResponseAction action) {
        try {
            List<TelemetryStreamVm> windowSamples = fetchIncidentTelemetryWindow(incident);
            if (!windowSamples.isEmpty()) {
                persistBackfilledBlackboxWindow(incident, action, windowSamples);
                return;
            }

            Optional<TelemetryStreamVm> latestTelemetry = telemetryClient != null
                    ? telemetryClient.getLatestByDroneId(incident.getDroneId())
                    : Optional.empty();
            BlackboxEntry entry = latestTelemetry.isPresent()
                    ? blackboxMapper.toEmergencyEntity(incident, action, latestTelemetry.get())
                    : blackboxMapper.toEmergencyEntity(incident, action);
            BlackboxEntry saved = blackboxRepo.save(entry);
            if (incident.getId() != null && saved != null) {
                var bbVm = blackboxMapper.toVm(saved);
                String incidentId = incident.getId();
                runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + incidentId, bbVm));
            }
        } catch (Exception e) {
            log.error("Failed to record emergency blackbox entry: {}", e.getMessage());
        }
    }

    private List<TelemetryStreamVm> fetchIncidentTelemetryWindow(EmergencyIncident incident) {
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
            telemetryClient.getLatestByDroneId(droneId).ifPresent(latest -> {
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
        for (TelemetryStreamVm s : validSorted) {
            long tsMs = s.timestamp().toInstant().toEpochMilli();
            boolean duplicate = deduped.stream().anyMatch(
                    prev -> Math.abs(prev.timestamp().toInstant().toEpochMilli() - tsMs) < BLACKBOX_DEDUP_TOLERANCE_MS);
            if (!duplicate) {
                deduped.add(s);
            }
        }
        return deduped;
    }

    private void persistBackfilledBlackboxWindow(
            EmergencyIncident incident,
            ResponseAction action,
            List<TelemetryStreamVm> samples
    ) {
        List<BlackboxEntry> existing = incident.getId() != null
                ? blackboxRepo.findByIncidentIdOrderByTimestampAsc(incident.getId())
                : List.of();
        if (existing == null) {
            existing = List.of();
        }

        long actionTargetEpochMs = ZonedDateTime.now().toInstant().toEpochMilli();
        int actionSampleIdx = samples.size() - 1;
        long bestDelta = Long.MAX_VALUE;
        for (int i = 0; i < samples.size(); i++) {
            long delta = Math.abs(samples.get(i).timestamp().toInstant().toEpochMilli() - actionTargetEpochMs);
            if (delta <= bestDelta) {
                bestDelta = delta;
                actionSampleIdx = i;
            }
        }

        List<BlackboxEntry> toSave = new ArrayList<>();
        List<Long> occupiedEpochs = new ArrayList<>();
        for (BlackboxEntry ex : existing) {
            if (ex != null && ex.getTimestamp() != null) {
                occupiedEpochs.add(ex.getTimestamp().toInstant().toEpochMilli());
            }
        }

        for (int i = 0; i < samples.size(); i++) {
            TelemetryStreamVm sample = samples.get(i);
            long sampleMs = sample.timestamp().toInstant().toEpochMilli();
            ResponseAction sampleAction = (i == actionSampleIdx) ? action : null;

            BlackboxEntry collidingExisting = null;
            for (BlackboxEntry ex : existing) {
                if (ex != null && ex.getTimestamp() != null
                        && Math.abs(ex.getTimestamp().toInstant().toEpochMilli() - sampleMs) < BLACKBOX_DEDUP_TOLERANCE_MS) {
                    collidingExisting = ex;
                    break;
                }
            }

            if (collidingExisting != null) {
                if (sampleAction != null && (collidingExisting.getCommandExecuted() == null
                        || collidingExisting.getCommandExecuted().isBlank())) {
                    collidingExisting.setCommandExecuted(sampleAction.name());
                    toSave.add(collidingExisting);
                }
                continue;
            }

            boolean collidesWithNew = occupiedEpochs.stream()
                    .anyMatch(ms -> Math.abs(ms - sampleMs) < BLACKBOX_DEDUP_TOLERANCE_MS);
            if (collidesWithNew) {
                continue;
            }

            BlackboxEntry mapped = blackboxMapper.toBackfillEntity(incident, sample, sampleAction);
            if (mapped != null) {
                toSave.add(mapped);
                occupiedEpochs.add(sampleMs);
            }
        }

        BlackboxEntry latestSaved = null;
        if (!toSave.isEmpty()) {
            List<BlackboxEntry> savedBatch = blackboxRepo.saveAll(toSave);
            if (savedBatch != null && !savedBatch.isEmpty()) {
                latestSaved = savedBatch.getLast();
            } else {
                latestSaved = toSave.getLast();
            }
        } else if (!existing.isEmpty()) {
            latestSaved = existing.getLast();
        }

        if (incident.getId() != null && latestSaved != null) {
            var bbVm = blackboxMapper.toVm(latestSaved);
            String incidentId = incident.getId();
            if (bbVm != null) {
                runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + incidentId, bbVm));
            }
        }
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

    private record DiversionSelection(HubLocationVm hub, PhysicsEnergyResult energy, boolean airspaceVerified) {
    }

    private record DiversionOutcome(DiversionSelection selected, String failureReason) {
    }

    private DiversionSelection selectDiversionHub(EmergencyIncident incident, double batteryPct) {
        if (hubClient == null || incident.getLatitude() == null || incident.getLongitude() == null) {
            return null;
        }
        return evaluateDiversionCandidates(incident, hubClient.getActiveHubs(), batteryPct).selected();
    }

    private DiversionOutcome evaluateDiversionCandidates(
            EmergencyIncident incident,
            List<HubLocationVm> rawHubs,
            double batteryPct) {
        if (rawHubs == null || rawHubs.isEmpty()) {
            return new DiversionOutcome(null, "No active safe zones available");
        }
        List<HubLocationVm> eligible = rawHubs.stream()
                .filter(h -> h != null && h.latitude() != null && h.longitude() != null)
                .filter(h -> h.status() == null || "active".equalsIgnoreCase(h.status()))
                .filter(h -> h.maxSimultaneousDrones() == null
                        || h.occupiedDrones() == null
                        || h.occupiedDrones() < h.maxSimultaneousDrones())
                .sorted(Comparator
                        .comparingInt((HubLocationVm h) -> Boolean.TRUE.equals(h.emiHazardPresent()) ? 1 : 0)
                        .thenComparingInt(h -> Boolean.FALSE.equals(h.geometryCompliant()) ? 1 : 0)
                        .thenComparingDouble(h -> calculateHaversineDistance(
                                incident.getLatitude(), incident.getLongitude(), h.latitude(), h.longitude())))
                .toList();

        if (eligible.isEmpty()) {
            return new DiversionOutcome(null, "No active safe zone with available capacity");
        }

        double altM = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
        boolean sawAirspaceClearHub = false;
        boolean failedBattery = false;
        for (HubLocationVm candidate : eligible) {
            double distanceMeters = calculateHaversineDistance(
                    incident.getLatitude(), incident.getLongitude(), candidate.latitude(), candidate.longitude());
            PhysicsEnergyResult energy = evaluatePhysicsEnergy(incident, distanceMeters, batteryPct);
            boolean verified = false;
            if (airspaceClient != null) {
                var checkReq = new AirspaceCheckPathRequestVm(
                        List.of(
                                new AirspaceCheckPointClientVm(incident.getLatitude(), incident.getLongitude(), altM),
                                new AirspaceCheckPointClientVm(candidate.latitude(), candidate.longitude(), altM)),
                        200.0);
                Optional<AirspaceCheckPathResponseVm> checkRes = airspaceClient.checkPath(checkReq);
                if (checkRes != null && checkRes.isPresent()) {
                    if (!checkRes.get().safe()) {
                        log.info("Skipping diversion hub {} due to airspace path violation", candidate.id());
                        continue;
                    }
                    verified = true;
                }
            }
            sawAirspaceClearHub = true;
            if (!energy.feasible()) {
                failedBattery = true;
                continue;
            }
            return new DiversionOutcome(new DiversionSelection(candidate, energy, verified), null);
        }
        String reason = (!sawAirspaceClearHub)
                ? "No airspace-clear active safe zone available"
                : (failedBattery ? "Insufficient battery to divert to reachable hub" : "No safe zone available");
        return new DiversionOutcome(null, reason);
    }

    private HubLocationVm findHubByIdFromActiveList(String hubId) {
        if (hubClient == null || hubId == null || hubId.isBlank()) {
            return null;
        }
        List<HubLocationVm> hubs = hubClient.getActiveHubs();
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
        if (plannedRoute == null || plannedRoute.coordinates() == null || plannedRoute.coordinates().size() < 2) {
            return List.of();
        }
        List<List<Double>> coords = plannedRoute.coordinates();
        int closestSegIdx = 0;
        double closestDistM = Double.MAX_VALUE;
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> a = coords.get(i);
            List<Double> b = coords.get(i + 1);
            if (a == null || b == null || a.size() < 2 || b.size() < 2
                    || a.get(0) == null || a.get(1) == null || b.get(0) == null || b.get(1) == null) {
                continue;
            }
            double midLat = (a.get(1) + b.get(1)) / 2.0;
            double midLon = (a.get(0) + b.get(0)) / 2.0;
            double d = Math.min(
                    calculateHaversineDistance(curLat, curLon, a.get(1), a.get(0)),
                    Math.min(
                            calculateHaversineDistance(curLat, curLon, b.get(1), b.get(0)),
                            calculateHaversineDistance(curLat, curLon, midLat, midLon)));
            if (d < closestDistM) {
                closestDistM = d;
                closestSegIdx = i;
            }
        }
        List<AirspaceCheckPointClientVm> points = new ArrayList<>();
        points.add(new AirspaceCheckPointClientVm(curLat, curLon, altM));
        AirspaceCheckPointClientVm prev = points.getFirst();
        for (int i = closestSegIdx; i >= 0; i--) {
            List<Double> c = coords.get(i);
            if (c == null || c.size() < 2 || c.get(0) == null || c.get(1) == null) {
                continue;
            }
            double wpLat = c.get(1);
            double wpLon = c.get(0);
            double wpAlt = (c.size() >= 3 && c.get(2) != null && c.get(2) > 2.0) ? Math.max(altM, c.get(2)) : altM;
            if (calculateHaversineDistance(prev.lat(), prev.lon(), wpLat, wpLon) > 5.0) {
                AirspaceCheckPointClientVm pt = new AirspaceCheckPointClientVm(wpLat, wpLon, wpAlt);
                points.add(pt);
                prev = pt;
            }
        }
        if (calculateHaversineDistance(prev.lat(), prev.lon(), hubLat, hubLon) > 5.0) {
            points.add(new AirspaceCheckPointClientVm(hubLat, hubLon, altM));
        }
        return points.size() >= 2 ? points : List.of();
    }

    private double calculatePathDistanceMeters(List<AirspaceCheckPointClientVm> points) {
        double total = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            total += calculateHaversineDistance(
                    points.get(i).lat(), points.get(i).lon(),
                    points.get(i + 1).lat(), points.get(i + 1).lon());
        }
        return total;
    }

    private static void attachRthBacktrackData(
            EmergencyIncident incident,
            List<AirspaceCheckPointClientVm> backtrackPts) {
        Map<String, Object> data = incident.getDetectionData() != null
                ? new LinkedHashMap<>(incident.getDetectionData())
                : new LinkedHashMap<>();
        data.put("rthMode", "BACKTRACK");
        List<Map<String, Object>> serialized = new ArrayList<>(backtrackPts.size());
        for (AirspaceCheckPointClientVm pt : backtrackPts) {
            serialized.add(Map.of("lat", pt.lat(), "lon", pt.lon(), "alt", pt.alt()));
        }
        data.put("backtrackWaypoints", serialized);
        incident.setDetectionData(data);
    }

    private PhysicsEnergyResult evaluatePhysicsEnergy(
            EmergencyIncident incident,
            double distanceMeters,
            double batteryPct) {
        DroneBriefVm drone = (droneClient != null && incident.getDroneId() != null)
                ? droneClient.getDroneById(incident.getDroneId()).orElse(null)
                : null;
        double capacityWh = positiveOrDefault(drone != null ? drone.batteryCapacityWh() : null, DEFAULT_BATTERY_CAPACITY_WH);
        double healthPct = positiveOrDefault(drone != null ? drone.batteryHealthPct() : null, DEFAULT_BATTERY_HEALTH_PCT);
        double hoverPowerW = positiveOrDefault(drone != null ? drone.hoverPowerW() : null, DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(drone != null ? drone.cruisePowerW() : null, DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(drone != null ? drone.cruiseSpeedMs() : null, DEFAULT_CRUISE_SPEED_MS);
        double windToleranceMs = positiveOrDefault(drone != null ? drone.windToleranceMs() : null, DEFAULT_WIND_TOLERANCE_MS);

        double windSpeedMs = extractNumericFromData(incident.getDetectionData(), "windSpeedMs", "windSpeed");
        double windFactor = 1.0 + WIND_DRAG_COEFFICIENT * (Math.max(0.0, windSpeedMs) / windToleranceMs);

        double cruiseTimeHours = (Math.max(0.0, distanceMeters) / cruiseSpeedMs) / 3600.0;
        double cruiseWh = cruisePowerW * cruiseTimeHours * windFactor;
        double hoverWh = hoverPowerW * (LANDING_HOVER_SECONDS / 3600.0);
        double climbWh = (cruiseWh + hoverWh) * CLIMB_SURCHARGE_FRACTION;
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
        if (data == null || data.isEmpty()) {
            return 0.0;
        }
        for (String key : keys) {
            Object val = data.get(key);
            if (val instanceof Number num) {
                return num.doubleValue();
            }
        }
        return 0.0;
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
}
