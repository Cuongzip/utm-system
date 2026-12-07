package com.utm.flight.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flight.kafka.FlightEventPublisher;
import com.utm.flight.mapper.FlightConformanceMapper;
import com.utm.flight.model.Flight;
import com.utm.flight.model.FlightConformance;
import com.utm.flight.model.FlightWaypoint;
import com.utm.flight.model.GeoJsonLineString;
import com.utm.flight.model.enumeration.ConformanceStatus;
import com.utm.flight.model.enumeration.FlightStatus;
import com.utm.flight.repository.FlightConformanceRepository;
import com.utm.flight.repository.FlightRepository;
import com.utm.flight.service.client.ConflictClientService;
import com.utm.flight.service.client.DroneClientService;
import com.utm.flight.service.client.EmergencyClientService;
import com.utm.flight.service.client.TelemetryClientService;
import com.utm.flight.viewmodel.client.TelemetryBriefVm;
import com.utm.flight.viewmodel.flight.FlightConformanceVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class FlightConformanceServiceImpl implements FlightConformanceService {

    private static final double EARTH_RADIUS_M = 6371000.0;
    private static final long DEFAULT_TELEMETRY_TIMEOUT_NON_CONFORMING_SEC = 10L;
    private static final long DEFAULT_TELEMETRY_TIMEOUT_CONTINGENT_SEC = 25L;
    private static final double DEFAULT_MIN_SAFE_ALTITUDE_M = 25.0;
    private static final double VERTICAL_CONTINGENT_THRESHOLD_M = 35.0;
    private static final double VERTICAL_EMERGENCY_THRESHOLD_M = 50.0;
    private static final double WAYPOINT_REACHED_THRESHOLD_M = 35.0;
    private static final double DEFAULT_CORRIDOR_RADIUS_M = 15.0;
    private static final double DEFAULT_ALTITUDE_BUFFER_M = 10.0;
    private static final double OI_MIN_CONFORMANCE_PERCENT = 95.0;
    private static final long OI_MAX_DURATION_PER_EXCURSION_SEC = 10L;
    private static final int OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR = 18;
    private static final long MAX_RECOVERABLE_NON_CONFORMING_SEC = 60L;
    private static final double TIME_SYNC_MAX_DIFFERENTIAL_SEC = 5.0;
    private static final long MIN_EVALUATED_SECONDS_FOR_RATE_BREACH = 20L;
    private static final long MAX_EVAL_DELTA_SEC = 300L;

    @Value("${utm.conformance.telemetry-warning-timeout-sec:10}")
    private long telemetryTimeoutNonConformingSec = DEFAULT_TELEMETRY_TIMEOUT_NON_CONFORMING_SEC;

    @Value("${utm.conformance.telemetry-contingent-timeout-sec:25}")
    private long telemetryTimeoutContingentSec = DEFAULT_TELEMETRY_TIMEOUT_CONTINGENT_SEC;

    @Value("${utm.conformance.min-safe-altitude-m:25.0}")
    private double minSafeAltitudeM = DEFAULT_MIN_SAFE_ALTITUDE_M;

    private final FlightRepository flightRepository;
    private final FlightConformanceRepository conformanceRepository;
    private final TelemetryClientService telemetryClientService;
    private final ConflictClientService conflictClientService;
    private final EmergencyClientService emergencyClientService;
    private final FlightConformanceMapper conformanceMapper;
    private final TransactionTemplate transactionTemplate;
    private final FlightEventPublisher flightEventPublisher;
    private final DroneClientService droneClientService;

    private final Map<String, Set<String>> reportedEmergencyTypes = new ConcurrentHashMap<>();
    private final Map<String, Integer> lastReachedWaypointIndex = new ConcurrentHashMap<>();
    private final Map<String, Double> lastKnownBatteryPct = new ConcurrentHashMap<>();
    private final Map<String, AltitudeOverrideState> commandedAltitudeOverrides = new ConcurrentHashMap<>();
    private final Map<String, List<List<Double>>> contingencyCorridors = new ConcurrentHashMap<>();

    private record AltitudeOverrideState(double targetAltitudeM, Instant expiresAt) {
    }

    @Autowired
    public FlightConformanceServiceImpl(
            FlightRepository flightRepository,
            FlightConformanceRepository conformanceRepository,
            TelemetryClientService telemetryClientService,
            ConflictClientService conflictClientService,
            EmergencyClientService emergencyClientService,
            FlightConformanceMapper conformanceMapper,
            TransactionTemplate transactionTemplate,
            @Autowired(required = false) FlightEventPublisher flightEventPublisher,
            @Autowired(required = false) DroneClientService droneClientService) {
        this.flightRepository = flightRepository;
        this.conformanceRepository = conformanceRepository;
        this.telemetryClientService = telemetryClientService;
        this.conflictClientService = conflictClientService;
        this.emergencyClientService = emergencyClientService;
        this.conformanceMapper = conformanceMapper;
        this.transactionTemplate = transactionTemplate;
        this.flightEventPublisher = flightEventPublisher;
        this.droneClientService = droneClientService;
    }

    @Override
    @Transactional(readOnly = true)
    public FlightConformanceVm getConformance(String flightId) {
        FlightConformance conformance = conformanceRepository.findByFlightId(flightId)
                .orElseGet(() -> {
                    Flight flight = flightRepository.findById(flightId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
                    return conformanceMapper.toEntity(flight);
                });

        return conformanceMapper.toVm(conformance);
    }

    @Override
    public FlightConformanceVm evaluateFlightConformance(String flightId) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));

        Optional<TelemetryBriefVm> telemetryOpt = telemetryClientService.getLatestFlightTelemetry(flight.getId());
        EvaluationOutcome outcome;
        if (transactionTemplate != null) {
            outcome = transactionTemplate.execute(status -> {
                Flight managed = flightRepository.findByIdForUpdate(flightId)
                        .or(() -> flightRepository.findById(flightId))
                        .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
                return evaluateAndPersist(managed, telemetryOpt);
            });
        } else {
            outcome = evaluateAndPersist(flight, telemetryOpt);
        }
        if (outcome == null) {
            throw new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId);
        }
        dispatchPostTxNotifications(outcome);
        return conformanceMapper.toVm(outcome.conformance());
    }

    @Override
    @Scheduled(fixedDelay = 5000)
    public void checkActiveFlightsConformance() {
        List<Flight> queriedFlights = flightRepository.findByStatusIn(
                List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED));
        List<Flight> activeFlights = queriedFlights != null ? queriedFlights : List.of();
        if (activeFlights.isEmpty()) {
            reportedEmergencyTypes.clear();
            lastReachedWaypointIndex.clear();
            lastKnownBatteryPct.clear();
            commandedAltitudeOverrides.clear();
            contingencyCorridors.clear();
            return;
        }

        Set<String> activeIds = new HashSet<>();
        for (Flight active : activeFlights) {
            if (active.getId() != null) {
                activeIds.add(active.getId());
            }
        }
        reportedEmergencyTypes.keySet().retainAll(activeIds);
        lastReachedWaypointIndex.keySet().retainAll(activeIds);
        lastKnownBatteryPct.keySet().retainAll(activeIds);
        commandedAltitudeOverrides.keySet().retainAll(activeIds);
        contingencyCorridors.keySet().retainAll(activeIds);

        Map<String, TelemetryBriefVm> activeTelemetry = telemetryClientService.getActiveTelemetryByFlight();
        log.debug("Running 4D conformance watchdog for {} active/diverted flight(s)", activeFlights.size());
        for (Flight flight : activeFlights) {
            try {
                Optional<TelemetryBriefVm> telemetryOpt = Optional.ofNullable(activeTelemetry.get(flight.getId()))
                        .or(() -> telemetryClientService.getLatestFlightTelemetry(flight.getId()));
                EvaluationOutcome outcome;
                if (transactionTemplate != null) {
                    outcome = transactionTemplate.execute(status -> flightRepository.findByIdForUpdate(flight.getId())
                            .or(() -> flightRepository.findById(flight.getId()))
                            .filter(managed -> managed.getStatus() == FlightStatus.ACTIVE
                                    || managed.getStatus() == FlightStatus.DIVERTED)
                            .map(managed -> evaluateAndPersist(managed, telemetryOpt))
                            .orElse(null));
                } else {
                    outcome = evaluateAndPersist(flight, telemetryOpt);
                }
                if (outcome != null) {
                    dispatchPostTxNotifications(outcome);
                }
            } catch (Exception ex) {
                log.error("Failed to evaluate conformance for flight '{}': {}", flight.getId(), ex.getMessage(), ex);
            }
        }
    }

    @Override
    public void recordCommandedAltitudeOverride(String flightId, Double targetAltitudeM) {
        if (flightId == null || flightId.isBlank() || targetAltitudeM == null) {
            return;
        }
        double clamped = Math.max(10.0, Math.min(500.0, targetAltitudeM));
        commandedAltitudeOverrides.put(flightId.trim(), new AltitudeOverrideState(clamped, null));
    }

    @Override
    public void clearCommandedAltitudeOverride(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        commandedAltitudeOverrides.remove(flightId.trim());
    }

    @Override
    public void releaseCommandedAltitudeOverrideWithGrace(String flightId, long graceSeconds) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        String key = flightId.trim();
        AltitudeOverrideState existing = commandedAltitudeOverrides.get(key);
        if (existing == null) {
            return;
        }
        long clampedSec = Math.max(5L, Math.min(120L, graceSeconds));
        commandedAltitudeOverrides.put(key,
                new AltitudeOverrideState(existing.targetAltitudeM(), Instant.now().plusSeconds(clampedSec)));
    }

    @Override
    public void recordContingencyCorridor(String flightId, List<List<Double>> corridorCoordinates) {
        if (flightId == null || flightId.isBlank() || corridorCoordinates == null || corridorCoordinates.size() < 2) {
            return;
        }
        List<List<Double>> sanitized = new ArrayList<>(corridorCoordinates.size());
        for (List<Double> pt : corridorCoordinates) {
            if (pt != null && pt.size() >= 2 && pt.get(0) != null && pt.get(1) != null) {
                if (pt.size() >= 3 && pt.get(2) != null) {
                    sanitized.add(List.of(pt.get(0), pt.get(1), pt.get(2)));
                } else {
                    sanitized.add(List.of(pt.get(0), pt.get(1)));
                }
            }
        }
        if (sanitized.size() >= 2) {
            contingencyCorridors.put(flightId.trim(), List.copyOf(sanitized));
        }
    }

    @Override
    public void clearContingencyCorridor(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        contingencyCorridors.remove(flightId.trim());
    }

    private EvaluationOutcome evaluateAndPersist(Flight flight, Optional<TelemetryBriefVm> telemetryOpt) {
        FlightConformance conformance = conformanceRepository.findByFlightId(flight.getId())
                .orElseGet(() -> conformanceMapper.toEntity(flight));

        List<ConflictNotice> conflictNotices = new ArrayList<>();
        List<EmergencyNotice> emergencyNotices = new ArrayList<>();
        Integer reachedWaypointIdx = null;

        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime previousEvaluatedAt = conformance.getLastEvaluatedAt();
        long evalDeltaSec = computeEvalDeltaSeconds(previousEvaluatedAt, now);
        conformance.setLastEvaluatedAt(now);
        syncPerFlightThresholds(flight, conformance);

        if (telemetryOpt.isEmpty()) {
            handleMissingTelemetry(flight, conformance, now, evalDeltaSec, conflictNotices, emergencyNotices);
            updateFlightStatusAndSave(flight, conformance);
            FlightConformance saved = conformanceRepository.save(conformance);
            return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
        }

        TelemetryBriefVm telemetry = telemetryOpt.get();
        if (telemetry.batteryPercentage() != null && flight.getId() != null) {
            lastKnownBatteryPct.put(flight.getId(), telemetry.batteryPercentage());
        }
        Double prevAlt = conformance.getCurrentAltitude();
        ZonedDateTime prevTime = conformance.getLastTelemetryTime();
        conformanceMapper.updateFromTelemetry(conformance, telemetry);
        String normalizedOpStatus = normalizeOperationalStatus(telemetry.operationalStatus());
        if (normalizedOpStatus != null) {
            conformance.setOperationalStatus(normalizedOpStatus);
        }
        Double rawDriftSec = telemetry.timestamp() != null
                ? Math.abs(Duration.between(telemetry.timestamp(), now).toMillis()) / 1000.0
                : null;
        if (rawDriftSec != null) {
            conformance.setLastTimeSyncDriftS(Math.round(rawDriftSec * 100.0) / 100.0);
        }

        TelemetryBriefVm effectiveTelemetry = resolveEffectiveTelemetry(flight, conformance, telemetry);
        Double effectiveAlt = telemetry.getEffectiveAltitudeAgl();

        long ageSeconds = Math.max(0, Duration.between(telemetry.getEffectiveTimestamp(), now).getSeconds());
        if (ageSeconds > telemetryTimeoutContingentSec) {
            String msg = String.format("Telemetry lost for %d seconds (exceeded %ds emergency threshold)",
                    ageSeconds, telemetryTimeoutContingentSec);
            recordNonNominalSla(conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
            transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg,
                    effectiveTelemetry, null, null, conflictNotices);
            if (markEmergencyReported(flight.getId(), "signal_lost")) {
                emergencyNotices.add(new EmergencyNotice(flight, "signal_lost", "critical", msg, effectiveTelemetry,
                        buildSignalLostDetectionData(ageSeconds, effectiveTelemetry)));
            }
            updateFlightStatusAndSave(flight, conformance);
            FlightConformance saved = conformanceRepository.save(conformance);
            return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
        }

        if (ageSeconds > telemetryTimeoutNonConformingSec) {
            String msg = String.format("Telemetry lost for %d seconds (exceeded %ds warning threshold)",
                    ageSeconds, telemetryTimeoutNonConformingSec);
            List<String> staleViolations = new ArrayList<>();
            staleViolations.add(msg);
            ConformanceStatus finalStaleStatus = resolveRecoverableTimeoutAndSla(
                    flight, conformance, ConformanceStatus.NON_CONFORMING, staleViolations,
                    evalDeltaSec, now, effectiveTelemetry, emergencyNotices);
            transitionStatus(flight, conformance, finalStaleStatus,
                    String.join("; ", staleViolations), effectiveTelemetry, null, null, conflictNotices);
            if (markEmergencyReported(flight.getId(), "signal_weak")) {
                emergencyNotices.add(new EmergencyNotice(flight, "signal_weak", "warning", msg, effectiveTelemetry,
                        buildSignalLostDetectionData(ageSeconds, effectiveTelemetry)));
            }
            updateFlightStatusAndSave(flight, conformance);
            FlightConformance saved = conformanceRepository.save(conformance);
            return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
        }

        if ("EMERGENCY".equals(normalizedOpStatus)) {
            String msg = "Remote ID emergency operational status declared";
            List<String> ridEmergencyViolations = new ArrayList<>();
            ridEmergencyViolations.add(msg);
            recordNonNominalSla(conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, ridEmergencyViolations);
            transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg,
                    effectiveTelemetry, null, null, conflictNotices);
            if (markEmergencyReported(flight.getId(), "rid_emergency")) {
                emergencyNotices.add(new EmergencyNotice(flight, "rid_emergency", "critical", msg,
                        effectiveTelemetry, Map.of("operationalStatus", "EMERGENCY")));
            }
            updateFlightStatusAndSave(flight, conformance);
            FlightConformance saved = conformanceRepository.save(conformance);
            return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
        }

        String modeUpper = telemetry.flightMode() != null ? telemetry.flightMode().trim().toUpperCase() : "";
        boolean isTakeoffOrLandingPhase = "TAKEOFF".equals(modeUpper)
                || "AUTO_TAKEOFF".equals(modeUpper)
                || "LANDING".equals(modeUpper)
                || "AUTO_LAND".equals(modeUpper)
                || "AUTO_PRECLAND".equals(modeUpper)
                || "LANDED".equals(modeUpper)
                || "STANDBY".equals(modeUpper)
                || "AUTO_READY".equals(modeUpper)
                || "EMERGENCY_STOP".equals(modeUpper);
        boolean isCommandedVerticalPhase = isTakeoffOrLandingPhase
                || "RTL".equals(modeUpper)
                || "AUTO_RTL".equals(modeUpper)
                || "DIVERT".equals(modeUpper)
                || "ALTITUDE_CHANGE".equals(modeUpper);

        if (!isCommandedVerticalPhase && effectiveAlt != null) {
            Double vz = null;
            if (telemetry.verticalSpeed() != null) {
                vz = telemetry.verticalSpeed();
            } else if (prevAlt != null && prevTime != null) {
                long dtMs = Duration.between(prevTime, telemetry.getEffectiveTimestamp()).toMillis();
                if (dtMs >= 500 && dtMs <= 10000) {
                    vz = (effectiveAlt - prevAlt) / (dtMs / 1000.0);
                }
            }
            if (vz != null && vz < -5.0) {
                String msg = String.format(
                        "Rapid descent rate %.1f m/s detected! Suspected motor or propulsion failure", vz);
                recordNonNominalSla(conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
                transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg,
                        effectiveTelemetry, null, null, conflictNotices);
                if (markEmergencyReported(flight.getId(), "motor_failure")) {
                    Map<String, Object> detectionData = new LinkedHashMap<>();
                    detectionData.put("descentRateMs", Math.round(vz * 10.0) / 10.0);
                    if (prevAlt != null) {
                        detectionData.put("previousAltitude", prevAlt);
                    }
                    detectionData.put("currentAltitude", effectiveAlt);
                    emergencyNotices.add(new EmergencyNotice(
                            flight, "motor_failure", "critical", msg, effectiveTelemetry, detectionData));
                }
                updateFlightStatusAndSave(flight, conformance);
                FlightConformance saved = conformanceRepository.save(conformance);
                return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
            }
        }

        Double battery = telemetry.batteryPercentage();
        if (battery != null) {
            if (battery <= 10.0) {
                String msg = String.format(
                        "Critical battery depletion: %.1f%%! Immediate failsafe landing or RTH required", battery);
                recordNonNominalSla(conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
                transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg,
                        effectiveTelemetry, null, null, conflictNotices);
                if (markEmergencyReported(flight.getId(), "battery_critical")) {
                    emergencyNotices.add(new EmergencyNotice(flight, "battery_critical", "critical", msg, effectiveTelemetry,
                            Map.of("batteryPercentage", battery)));
                }
                updateFlightStatusAndSave(flight, conformance);
                FlightConformance saved = conformanceRepository.save(conformance);
                return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
            } else if (battery <= 20.0
                    && (conformance.getStatus() == ConformanceStatus.CONFORMANT
                            || conformance.getStatus() == ConformanceStatus.UNKNOWN)) {
                String msg = String.format("Low battery level: %.1f%%. Return to base recommended", battery);
                transitionStatus(flight, conformance, ConformanceStatus.NON_CONFORMING, msg,
                        effectiveTelemetry, null, null, conflictNotices);
                if (markEmergencyReported(flight.getId(), "battery_low")) {
                    emergencyNotices.add(new EmergencyNotice(flight, "battery_low", "warning", msg, effectiveTelemetry,
                            Map.of("batteryPercentage", battery)));
                }
            }
        }

        boolean isRidFailure = "REMOTE_ID_SYSTEM_FAILURE".equals(normalizedOpStatus);
        boolean isTimeSyncBreached = telemetry.isExternalSource()
                && rawDriftSec != null
                && rawDriftSec > TIME_SYNC_MAX_DIFFERENTIAL_SEC;
        boolean isScheduleOverrun = isAirborneBeyondSchedule(flight, normalizedOpStatus, modeUpper, effectiveAlt, now);

        if (telemetry.latitude() == null || telemetry.longitude() == null || effectiveAlt == null) {
            List<String> nonSpatialViolations = new ArrayList<>();
            appendRegulatoryViolations(nonSpatialViolations, isRidFailure, isTimeSyncBreached, rawDriftSec, isScheduleOverrun);
            if (!nonSpatialViolations.isEmpty() || (battery != null && battery <= 20.0)) {
                ConformanceStatus candidateStatus = ConformanceStatus.NON_CONFORMING;
                ConformanceStatus finalStatus = resolveRecoverableTimeoutAndSla(
                        flight, conformance, candidateStatus, nonSpatialViolations,
                        evalDeltaSec, now, effectiveTelemetry, emergencyNotices);
                String summary = nonSpatialViolations.isEmpty()
                        ? "Low battery level requires return to base"
                        : String.join("; ", nonSpatialViolations);
                transitionStatus(flight, conformance, finalStatus, summary,
                        effectiveTelemetry, null, null, conflictNotices);
            } else {
                conformance.setViolations(null);
                ConformanceStatus preservedStatus = conformance.getStatus() != null
                        ? conformance.getStatus()
                        : ConformanceStatus.UNKNOWN;
                if (preservedStatus == ConformanceStatus.NON_CONFORMING || preservedStatus == ConformanceStatus.CONTINGENT) {
                    ConformanceStatus finalStatus = resolveRecoverableTimeoutAndSla(
                            flight, conformance, preservedStatus, nonSpatialViolations,
                            evalDeltaSec, now, effectiveTelemetry, emergencyNotices);
                    if (finalStatus != preservedStatus) {
                        transitionStatus(flight, conformance, finalStatus,
                                String.join("; ", nonSpatialViolations), effectiveTelemetry, null, null, conflictNotices);
                    }
                } else {
                    recordNominalSla(conformance, evalDeltaSec, false);
                }
            }
            updateFlightStatusAndSave(flight, conformance);
            FlightConformance saved = conformanceRepository.save(conformance);
            return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
        }

        List<List<Double>> routeCoordinates = extractRouteCoordinates(flight.getPlannedRoute());
        List<List<Double>> activeContingency = null;
        if (flight.getStatus() == FlightStatus.DIVERTED && flight.getId() != null) {
            activeContingency = contingencyCorridors.get(flight.getId());
            if (activeContingency == null || activeContingency.size() < 2) {
                List<List<Double>> persistedContingency = extractRouteCoordinates(flight.getContingencyRoute());
                if (persistedContingency.size() >= 2) {
                    contingencyCorridors.put(flight.getId(), persistedContingency);
                    activeContingency = persistedContingency;
                }
            }
        }
        List<List<Double>> corridorCoordinates = (activeContingency != null && activeContingency.size() >= 2)
                ? activeContingency
                : routeCoordinates;
        Double cruisingAltitude = flight.getCruisingAltitudeM();

        ReachedWaypointInfo reachedInfo = flight.getStatus() == FlightStatus.DIVERTED
                ? null
                : detectReachedWaypoint(flight, telemetry.latitude(), telemetry.longitude(), routeCoordinates);
        reachedWaypointIdx = reachedInfo != null ? reachedInfo.waypointSequence() : null;
        boolean holdForConfirmation = reachedInfo != null && reachedInfo.waitForConfirmation();

        CrossTrackResult result = calculateCrossTrackError(
                telemetry.latitude(),
                telemetry.longitude(),
                effectiveAlt,
                corridorCoordinates,
                cruisingAltitude);

        double effectiveVerticalErrorM = computeEffectiveVerticalErrorM(
                flight, effectiveAlt, isTakeoffOrLandingPhase, result, conformance.getAltitudeBufferM());

        conformance.setCrossTrackErrorM(Math.round(result.crossTrackDistanceM() * 10.0) / 10.0);
        conformance.setVerticalErrorM(Math.round(effectiveVerticalErrorM * 10.0) / 10.0);

        boolean hadPreviousTrajectoryViolations = conformance.getViolations() != null
                && !conformance.getViolations().isEmpty();
        List<String> violations = new ArrayList<>();
        boolean isLateralBreached = result.crossTrackDistanceM() > conformance.getCorridorRadiusM();
        boolean isPlannedTerminalRamp = !isLateralBreached
                && result.expectedAltitudeM() < minSafeAltitudeM
                && result.verticalErrorM() <= 2.0;
        boolean isFloorBreached = !isTakeoffOrLandingPhase && !isPlannedTerminalRamp && effectiveAlt < minSafeAltitudeM;
        Double maxAuthorizedAlt = flight.getMaxAltitudeM() != null && flight.getMaxAltitudeM() > 0.0
                ? flight.getMaxAltitudeM()
                : null;
        boolean isCeilingBreached = maxAuthorizedAlt != null
                && effectiveAlt > maxAuthorizedAlt + conformance.getAltitudeBufferM();
        boolean isVerticalBreached = !isCommandedVerticalPhase
                && effectiveVerticalErrorM > conformance.getAltitudeBufferM();
        boolean anyVerticalBreach = isVerticalBreached || isFloorBreached || isCeilingBreached;
        boolean severeVerticalBreach = isFloorBreached
                || isCeilingBreached
                || (!isCommandedVerticalPhase && effectiveVerticalErrorM > VERTICAL_CONTINGENT_THRESHOLD_M);

        if (isLateralBreached) {
            violations.add(String.format("Cross-track deviation %.1fm exceeds corridor radius %.1fm",
                    result.crossTrackDistanceM(), conformance.getCorridorRadiusM()));
        }
        if (isFloorBreached) {
            violations.add(String.format("Altitude %.1fm falls below minimum safe altitude %.1fm",
                    effectiveAlt, minSafeAltitudeM));
        }
        if (isCeilingBreached) {
            violations.add(String.format("Altitude %.1fm exceeds maximum authorized ceiling %.1fm",
                    effectiveAlt, maxAuthorizedAlt));
        }
        if (isVerticalBreached) {
            violations.add(String.format("Vertical deviation %.1fm exceeds altitude buffer %.1fm",
                    effectiveVerticalErrorM, conformance.getAltitudeBufferM()));
        }
        appendRegulatoryViolations(violations, isRidFailure, isTimeSyncBreached, rawDriftSec, isScheduleOverrun);

        boolean executingDivergenceCorridor = flight.getStatus() == FlightStatus.DIVERTED
                && activeContingency != null && activeContingency.size() >= 2;
        boolean hasTrajectoryBreach = isLateralBreached || anyVerticalBreach;
        boolean isLowBattery = !executingDivergenceCorridor && battery != null && battery <= 20.0;
        if (isLowBattery) {
            violations.add(String.format("Low battery level %.1f%% requires return to base", battery));
        }

        ConformanceStatus tentativeStatus;
        if (result.crossTrackDistanceM() > 30.0 || severeVerticalBreach || (isLateralBreached && anyVerticalBreach)) {
            tentativeStatus = ConformanceStatus.CONTINGENT;
        } else if (hasTrajectoryBreach || isRidFailure || isTimeSyncBreached
                || (!executingDivergenceCorridor && isScheduleOverrun) || isLowBattery) {
            tentativeStatus = ConformanceStatus.NON_CONFORMING;
        } else {
            tentativeStatus = ConformanceStatus.CONFORMANT;
        }

        ConformanceStatus finalStatus = resolveRecoverableTimeoutAndSla(
                flight, conformance, tentativeStatus, violations, evalDeltaSec, now,
                effectiveTelemetry, emergencyNotices);

        boolean recoveredToConformant = false;
        String corridorAlertType = (isLateralBreached && anyVerticalBreach)
                ? "3D_VOLUME_BREACH"
                : (isLateralBreached ? "LATERAL_CORRIDOR_BREACH" : "VERTICAL_ALTITUDE_BREACH");
        String conflictType = hasTrajectoryBreach ? "geofence_violation" : null;
        String alertType = hasTrajectoryBreach ? corridorAlertType : null;

        if (finalStatus == ConformanceStatus.CONTINGENT) {
            String message = violations.isEmpty()
                    ? "Contingency conformance state triggered"
                    : String.join("; ", violations);
            transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT,
                    message, effectiveTelemetry, conflictType, alertType, conflictNotices,
                    hasTrajectoryBreach && !hadPreviousTrajectoryViolations);
            boolean criticalFloorBreach = !isTakeoffOrLandingPhase && !isPlannedTerminalRamp
                    && effectiveAlt < (minSafeAltitudeM - 10.0);
            boolean criticalVerticalBreach = !isCommandedVerticalPhase
                    && effectiveVerticalErrorM > VERTICAL_EMERGENCY_THRESHOLD_M;
            if ((result.crossTrackDistanceM() > 50.0 || criticalFloorBreach || criticalVerticalBreach)
                    && markEmergencyReported(flight.getId(), "geofence_breach")) {
                Map<String, Object> breachData = new LinkedHashMap<>();
                breachData.put("crossTrackDistanceM", result.crossTrackDistanceM());
                breachData.put("verticalErrorM", effectiveVerticalErrorM);
                breachData.put("altitude", effectiveAlt);
                emergencyNotices.add(new EmergencyNotice(flight, "geofence_breach", "critical",
                        "Severe 4D trajectory deviation: " + String.join("; ", violations), effectiveTelemetry,
                        breachData));
            }
        } else if (finalStatus == ConformanceStatus.NON_CONFORMING) {
            if (!violations.isEmpty() || hasTrajectoryBreach) {
                String message = violations.isEmpty()
                        ? "Non-conforming flight parameters detected"
                        : String.join("; ", violations);
                transitionStatus(flight, conformance, ConformanceStatus.NON_CONFORMING,
                        message, effectiveTelemetry, conflictType, alertType, conflictNotices,
                        hasTrajectoryBreach && !hadPreviousTrajectoryViolations);
            }
        } else {
            ConformanceStatus prevStatus = conformance.getStatus();
            transitionStatus(flight, conformance, ConformanceStatus.CONFORMANT,
                    "Drone on planned 4D corridor trajectory", effectiveTelemetry,
                    null, null, conflictNotices);
            if (prevStatus == ConformanceStatus.NON_CONFORMING || prevStatus == ConformanceStatus.CONTINGENT) {
                recoveredToConformant = true;
            }
            reportedEmergencyTypes.remove(flight.getId());
        }

        updateFlightStatusAndSave(flight, conformance);
        FlightConformance saved = conformanceRepository.save(conformance);
        return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices,
                reachedWaypointIdx, holdForConfirmation, recoveredToConformant);
    }

    private void dispatchPostTxNotifications(EvaluationOutcome outcome) {
        for (ConflictNotice notice : outcome.conflictNotices()) {
            conflictClientService.reportConformanceConflict(
                    notice.flight(), notice.conformance(), notice.telemetry(), notice.message(),
                    notice.conflictType(), notice.alertType());
        }
        if (outcome.recoveredToConformant() && outcome.flight() != null && outcome.flight().getId() != null) {
            conflictClientService.resolveConformanceConflicts(
                    outcome.flight().getId(),
                    "Flight returned to planned 4D corridor and C2 link nominal");
        }
        for (EmergencyNotice notice : outcome.emergencyNotices()) {
            emergencyClientService.reportIncident(
                    notice.flight(), notice.emergencyType(), notice.severity(), notice.message(),
                    notice.telemetry(), notice.detectionData());
        }
        if (outcome.reachedWaypointIndex() != null) {
            if (outcome.waitForConfirmation() && droneClientService != null && outcome.flight().getDroneId() != null) {
                droneClientService.sendDroneCommand(
                        outcome.flight().getDroneId(),
                        "HOVER",
                        outcome.flight().getId(),
                        String.format("{\"reason\":\"Waypoint #%d requires operator confirmation\",\"waypointIndex\":%d}",
                                outcome.reachedWaypointIndex(), outcome.reachedWaypointIndex()));
            }
            if (flightEventPublisher != null) {
                if (outcome.waitForConfirmation()) {
                    flightEventPublisher.publish(
                            FlightLifecycleEvent.FLIGHT_WAYPOINT_REACHED,
                            outcome.flight(),
                            null,
                            outcome.reachedWaypointIndex(),
                            "Reached waypoint #" + outcome.reachedWaypointIndex() + " (awaiting operator confirmation)",
                            true);
                } else {
                    flightEventPublisher.publish(
                            FlightLifecycleEvent.FLIGHT_WAYPOINT_REACHED,
                            outcome.flight(),
                            null,
                            outcome.reachedWaypointIndex(),
                            "Reached route waypoint #" + outcome.reachedWaypointIndex());
                }
            }
        }
    }

    private record ReachedWaypointInfo(int waypointSequence, boolean waitForConfirmation) {
    }

    private boolean markEmergencyReported(String flightId, String emergencyType) {
        if (flightId == null || emergencyType == null) {
            return true;
        }
        return reportedEmergencyTypes
                .computeIfAbsent(flightId, k -> ConcurrentHashMap.newKeySet())
                .add(emergencyType);
    }

    private ReachedWaypointInfo detectReachedWaypoint(
            Flight flight,
            double lat,
            double lon,
            List<List<Double>> routeCoordinates
    ) {
        String flightId = flight != null ? flight.getId() : null;
        if (flightId == null) {
            return null;
        }

        List<FlightWaypoint> structuredWaypoints = flight.getWaypoints();
        if (structuredWaypoints != null && !structuredWaypoints.isEmpty()) {
            int lastReached = lastReachedWaypointIndex.getOrDefault(flightId, -1);
            ReachedWaypointInfo newlyReached = null;
            for (int idx = lastReached + 1; idx < structuredWaypoints.size(); idx++) {
                FlightWaypoint wp = structuredWaypoints.get(idx);
                if (wp == null || wp.latitude() == null || wp.longitude() == null) {
                    continue;
                }
                double dist = calculateHaversineDistance(lat, lon, wp.latitude(), wp.longitude());
                if (dist <= WAYPOINT_REACHED_THRESHOLD_M) {
                    lastReachedWaypointIndex.put(flightId, idx);
                    int reportedSeq = wp.sequence() != null ? wp.sequence() : (idx + 1);
                    newlyReached = new ReachedWaypointInfo(reportedSeq, Boolean.TRUE.equals(wp.waitForConfirmation()));
                }
            }
            return newlyReached;
        }

        if (routeCoordinates == null || routeCoordinates.size() < 2) {
            return null;
        }
        int lastReached = lastReachedWaypointIndex.getOrDefault(flightId, -1);
        Integer newlyReached = null;
        for (int idx = lastReached + 1; idx < routeCoordinates.size(); idx++) {
            List<Double> coord = routeCoordinates.get(idx);
            if (coord == null || coord.size() < 2) {
                continue;
            }
            double dist = calculateHaversineDistance(lat, lon, coord.get(1), coord.get(0));
            if (dist <= WAYPOINT_REACHED_THRESHOLD_M) {
                lastReachedWaypointIndex.put(flightId, idx);
                newlyReached = idx;
            }
        }
        return newlyReached != null ? new ReachedWaypointInfo(newlyReached, false) : null;
    }

    private void updateFlightStatusAndSave(Flight flight, FlightConformance conformance) {
        boolean conformanceChanged = flight.getConformanceStatus() != conformance.getStatus();
        boolean operationalIntentChanged = false;
        if (flight.getStatus() == com.utm.flight.model.enumeration.FlightStatus.ACTIVE
                || flight.getStatus() == com.utm.flight.model.enumeration.FlightStatus.DIVERTED) {
            com.utm.flight.model.enumeration.OperationalIntentState desiredState = switch (conformance.getStatus()) {
                case CONFORMANT -> (flight.getStatus() == FlightStatus.DIVERTED
                        && flight.getOperationalIntentState() == com.utm.flight.model.enumeration.OperationalIntentState.CONTINGENT)
                                ? com.utm.flight.model.enumeration.OperationalIntentState.CONTINGENT
                                : com.utm.flight.model.enumeration.OperationalIntentState.ACTIVATED;
                case NON_CONFORMING -> (flight.getStatus() == FlightStatus.DIVERTED
                        && flight.getOperationalIntentState() == com.utm.flight.model.enumeration.OperationalIntentState.CONTINGENT)
                                ? com.utm.flight.model.enumeration.OperationalIntentState.CONTINGENT
                                : com.utm.flight.model.enumeration.OperationalIntentState.NONCONFORMING;
                case CONTINGENT -> com.utm.flight.model.enumeration.OperationalIntentState.CONTINGENT;
                default -> flight.getOperationalIntentState();
            };
            if (desiredState != null && flight.getOperationalIntentState() != desiredState) {
                flight.setOperationalIntentState(desiredState);
                operationalIntentChanged = true;
            }
        }
        if (conformanceChanged || operationalIntentChanged) {
            flight.setConformanceStatus(conformance.getStatus());
            flightRepository.save(flight);
        }
    }

    void setTelemetryTimeouts(long warningTimeoutSec, long contingentTimeoutSec) {
        this.telemetryTimeoutNonConformingSec = warningTimeoutSec;
        this.telemetryTimeoutContingentSec = contingentTimeoutSec;
    }

    private TelemetryBriefVm resolveEffectiveTelemetry(
            Flight flight,
            FlightConformance conformance,
            TelemetryBriefVm liveTelemetry) {
        if (liveTelemetry != null && liveTelemetry.latitude() != null && liveTelemetry.longitude() != null) {
            return liveTelemetry;
        }
        Double lat = conformance != null ? conformance.getCurrentLatitude() : null;
        Double lon = conformance != null ? conformance.getCurrentLongitude() : null;
        Double alt = conformance != null ? conformance.getCurrentAltitude() : null;

        if ((lat == null || lon == null) && flight != null) {
            List<List<Double>> coords = extractRouteCoordinates(flight.getPlannedRoute());
            if (!coords.isEmpty() && coords.getFirst() != null && coords.getFirst().size() >= 2) {
                lon = coords.getFirst().get(0);
                lat = coords.getFirst().get(1);
                if (alt == null && coords.getFirst().size() >= 3) {
                    alt = coords.getFirst().get(2);
                }
            } else if (flight.getWaypoints() != null && !flight.getWaypoints().isEmpty()) {
                FlightWaypoint firstWp = flight.getWaypoints().getFirst();
                if (firstWp != null) {
                    lat = firstWp.latitude();
                    lon = firstWp.longitude();
                    if (alt == null) {
                        alt = firstWp.altitude();
                    }
                }
            }
        }
        if (alt == null && flight != null) {
            alt = flight.getCruisingAltitudeM() != null ? flight.getCruisingAltitudeM() : 50.0;
        }
        Double battery = liveTelemetry != null && liveTelemetry.batteryPercentage() != null
                ? liveTelemetry.batteryPercentage()
                : (flight != null && flight.getId() != null ? lastKnownBatteryPct.get(flight.getId()) : null);
        ZonedDateTime ts = liveTelemetry != null && liveTelemetry.timestamp() != null
                ? liveTelemetry.timestamp()
                : (conformance != null ? conformance.getLastTelemetryTime() : null);

        return new TelemetryBriefVm(
                lat,
                lon,
                alt,
                conformance != null ? conformance.getCurrentSpeed() : null,
                conformance != null ? conformance.getCurrentHeading() : null,
                battery,
                ts);
    }

    private Map<String, Object> buildSignalLostDetectionData(long lostSeconds, TelemetryBriefVm effectiveTel) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("lostSeconds", lostSeconds);
        if (effectiveTel != null && effectiveTel.batteryPercentage() != null) {
            data.put("batteryPercentage", effectiveTel.batteryPercentage());
        }
        return data;
    }

    private void transitionStatus(Flight flight, FlightConformance conformance,
            ConformanceStatus newStatus, String message,
            TelemetryBriefVm telemetry, String conflictType, String alertType,
            List<ConflictNotice> conflictNotices) {
        transitionStatus(flight, conformance, newStatus, message, telemetry,
                conflictType, alertType, conflictNotices, false);
    }

    private void transitionStatus(Flight flight, FlightConformance conformance,
            ConformanceStatus newStatus, String message,
            TelemetryBriefVm telemetry, String conflictType, String alertType,
            List<ConflictNotice> conflictNotices, boolean reportNewTrajectoryViolation) {
        ConformanceStatus prevStatus = conformance.getStatus();
        conformance.setStatus(newStatus);

        if (prevStatus != newStatus
                || (reportNewTrajectoryViolation && newStatus == ConformanceStatus.NON_CONFORMING)) {
            if (prevStatus != newStatus) {
                log.info("Flight '{}' conformance transitioned: {} -> {}. Message: {}",
                        flight.getId(), prevStatus, newStatus, message);
            }

            if ((newStatus == ConformanceStatus.NON_CONFORMING || newStatus == ConformanceStatus.CONTINGENT)
                    && conflictType != null && !conflictType.isBlank()) {
                log.warn(
                        "{} breach detected for Flight '{}' (Flight Number: {}). Reporting conflict to conflict service.",
                        newStatus, flight.getId(), flight.getFlightNumber());
                conflictNotices.add(new ConflictNotice(
                        flight, conformance, telemetry, message, conflictType, alertType));
            }
        }
    }

    private void handleMissingTelemetry(Flight flight, FlightConformance conformance, ZonedDateTime now,
            long evalDeltaSec, List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices) {
        if (flight.getStatus() == FlightStatus.ACTIVE || flight.getStatus() == FlightStatus.DIVERTED) {
            ZonedDateTime referenceTime = conformance.getLastTelemetryTime() != null
                    ? conformance.getLastTelemetryTime()
                    : (flight.getActualDeparture() != null ? flight.getActualDeparture() : now);

            long missingSec = Math.max(0, Duration.between(referenceTime, now).getSeconds());
            TelemetryBriefVm effectiveTelemetry = resolveEffectiveTelemetry(flight, conformance, null);

            if (missingSec > telemetryTimeoutContingentSec) {
                String msg = String.format("Telemetry stream absent for %d seconds (exceeded %ds emergency threshold)",
                        missingSec, telemetryTimeoutContingentSec);
                recordNonNominalSla(conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
                transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg,
                        effectiveTelemetry, null, null, conflictNotices);
                if (markEmergencyReported(flight.getId(), "signal_lost")) {
                    emergencyNotices.add(new EmergencyNotice(flight, "signal_lost", "critical", msg,
                            effectiveTelemetry, buildSignalLostDetectionData(missingSec, effectiveTelemetry)));
                }
            } else if (missingSec > telemetryTimeoutNonConformingSec) {
                String msg = "Telemetry lost for " + missingSec + " seconds";
                List<String> staleViolations = new ArrayList<>();
                staleViolations.add(msg);
                ConformanceStatus finalStatus = resolveRecoverableTimeoutAndSla(
                        flight, conformance, ConformanceStatus.NON_CONFORMING, staleViolations,
                        evalDeltaSec, now, effectiveTelemetry, emergencyNotices);
                transitionStatus(flight, conformance, finalStatus,
                        String.join("; ", staleViolations), effectiveTelemetry, null, null, conflictNotices);
                if (markEmergencyReported(flight.getId(), "signal_weak")) {
                    emergencyNotices.add(new EmergencyNotice(flight, "signal_weak", "warning", msg,
                            effectiveTelemetry, buildSignalLostDetectionData(missingSec, effectiveTelemetry)));
                }
            } else {
                recordNominalSla(conformance, evalDeltaSec, false);
            }
        }
    }

    private void syncPerFlightThresholds(Flight flight, FlightConformance conformance) {
        if (flight != null && flight.getCorridorRadiusM() != null) {
            conformance.setCorridorRadiusM(flight.getCorridorRadiusM());
        } else if (conformance.getCorridorRadiusM() == null) {
            conformance.setCorridorRadiusM(DEFAULT_CORRIDOR_RADIUS_M);
        }
        if (flight != null && flight.getAltitudeBufferM() != null) {
            conformance.setAltitudeBufferM(flight.getAltitudeBufferM());
        } else if (conformance.getAltitudeBufferM() == null) {
            conformance.setAltitudeBufferM(DEFAULT_ALTITUDE_BUFFER_M);
        }
    }

    private String normalizeOperationalStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        String compact = rawStatus.trim().replace("_", "").replace("-", "");
        return switch (compact.toUpperCase(Locale.ROOT)) {
            case "UNDECLARED" -> "UNDECLARED";
            case "GROUND" -> "GROUND";
            case "AIRBORNE" -> "AIRBORNE";
            case "EMERGENCY" -> "EMERGENCY";
            case "REMOTEIDSYSTEMFAILURE" -> "REMOTE_ID_SYSTEM_FAILURE";
            default -> rawStatus.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        };
    }

    private long computeEvalDeltaSeconds(ZonedDateTime previousEvaluatedAt, ZonedDateTime now) {
        if (previousEvaluatedAt == null || now == null) {
            return 0L;
        }
        long diff = Duration.between(previousEvaluatedAt, now).getSeconds();
        return Math.max(0L, Math.min(diff, MAX_EVAL_DELTA_SEC));
    }

    private boolean isAirborneBeyondSchedule(
            Flight flight,
            String normalizedOpStatus,
            String modeUpper,
            Double effectiveAlt,
            ZonedDateTime now) {
        if (flight == null || flight.getScheduledArrival() == null || !now.isAfter(flight.getScheduledArrival())) {
            return false;
        }
        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            return false;
        }
        boolean isGrounded = "GROUND".equals(normalizedOpStatus)
                || "LANDED".equals(modeUpper)
                || "STANDBY".equals(modeUpper)
                || "AUTO_READY".equals(modeUpper)
                || (effectiveAlt != null && effectiveAlt <= 1.0 && !"AIRBORNE".equals(normalizedOpStatus));
        return !isGrounded;
    }

    private void appendRegulatoryViolations(
            List<String> violations,
            boolean isRidFailure,
            boolean isTimeSyncBreached,
            Double rawDriftSec,
            boolean isScheduleOverrun) {
        if (isRidFailure) {
            violations.add("Remote ID broadcast failure reported (REMOTE_ID_SYSTEM_FAILURE)");
        }
        if (isTimeSyncBreached && rawDriftSec != null) {
            violations.add(String.format("Telemetry time-sync drift %.2fs exceeds %.1fs limit",
                    rawDriftSec, TIME_SYNC_MAX_DIFFERENTIAL_SEC));
        }
        if (isScheduleOverrun) {
            violations.add("Flight airborne past authorized scheduled arrival time");
        }
    }

    private void recordNominalSla(FlightConformance conformance, long evalDeltaSec, boolean resetExcursion) {
        long prevTotal = conformance.getTotalEvaluatedSeconds() != null ? conformance.getTotalEvaluatedSeconds() : 0L;
        long totalEval = prevTotal + evalDeltaSec;
        long totalNonConf = conformance.getTotalNonConformingSeconds() != null
                ? conformance.getTotalNonConformingSeconds()
                : 0L;
        conformance.setTotalEvaluatedSeconds(totalEval);
        conformance.setTotalNonConformingSeconds(totalNonConf);
        updateConformanceRate(conformance, totalEval, totalNonConf);
        if (resetExcursion) {
            conformance.setNonConformingSince(null);
            conformance.setCurrentExcursionStartedAt(null);
        }
    }

    private void beginExcursionIfNeeded(
            FlightConformance conformance,
            ConformanceStatus status,
            ZonedDateTime now) {
        if (conformance.getCurrentExcursionStartedAt() == null) {
            conformance.setCurrentExcursionStartedAt(now);
            int prevCount = conformance.getExcursionCount() != null ? conformance.getExcursionCount() : 0;
            conformance.setExcursionCount(prevCount + 1);
        }
        if (status == ConformanceStatus.NON_CONFORMING && conformance.getNonConformingSince() == null) {
            conformance.setNonConformingSince(now);
        }
    }

    private void recordNonNominalSla(
            FlightConformance conformance,
            ConformanceStatus status,
            long evalDeltaSec,
            ZonedDateTime now,
            List<String> violations) {
        beginExcursionIfNeeded(conformance, status, now);
        long prevTotal = conformance.getTotalEvaluatedSeconds() != null ? conformance.getTotalEvaluatedSeconds() : 0L;
        long prevNonConf = conformance.getTotalNonConformingSeconds() != null
                ? conformance.getTotalNonConformingSeconds()
                : 0L;
        long totalEval = prevTotal + evalDeltaSec;
        long totalNonConf = prevNonConf + evalDeltaSec;
        conformance.setTotalEvaluatedSeconds(totalEval);
        conformance.setTotalNonConformingSeconds(totalNonConf);
        updateConformanceRate(conformance, totalEval, totalNonConf);
        conformance.setViolations(violations == null || violations.isEmpty() ? null : new ArrayList<>(violations));
    }

    private ConformanceStatus resolveRecoverableTimeoutAndSla(
            Flight flight,
            FlightConformance conformance,
            ConformanceStatus tentativeStatus,
            List<String> violations,
            long evalDeltaSec,
            ZonedDateTime now,
            TelemetryBriefVm effectiveTelemetry,
            List<EmergencyNotice> emergencyNotices) {
        ConformanceStatus resolved = tentativeStatus;
        if (resolved == ConformanceStatus.NON_CONFORMING || resolved == ConformanceStatus.CONTINGENT) {
            beginExcursionIfNeeded(conformance, resolved, now);
            long excursionDurationSec = Math.max(0L,
                    Duration.between(conformance.getCurrentExcursionStartedAt(), now).getSeconds());
            if (excursionDurationSec > OI_MAX_DURATION_PER_EXCURSION_SEC) {
                violations.add(String.format("Excursion duration %ds exceeded %ds ASTM F3548 limit",
                        excursionDurationSec, OI_MAX_DURATION_PER_EXCURSION_SEC));
            }
        }

        long prevTotal = conformance.getTotalEvaluatedSeconds() != null ? conformance.getTotalEvaluatedSeconds() : 0L;
        long prevNonConf = conformance.getTotalNonConformingSeconds() != null
                ? conformance.getTotalNonConformingSeconds()
                : 0L;
        long totalEval = prevTotal + evalDeltaSec;
        boolean currentlyNonNominal = resolved == ConformanceStatus.NON_CONFORMING
                || resolved == ConformanceStatus.CONTINGENT;
        long totalNonConf = prevNonConf + (currentlyNonNominal ? evalDeltaSec : 0L);
        conformance.setTotalEvaluatedSeconds(totalEval);
        conformance.setTotalNonConformingSeconds(totalNonConf);
        double rate = updateConformanceRate(conformance, totalEval, totalNonConf);

        int excursionCount = conformance.getExcursionCount() != null ? conformance.getExcursionCount() : 0;
        double flightHours = Math.max(1.0, totalEval / 3600.0);
        double excursionsPerHour = excursionCount / flightHours;
        if (excursionsPerHour > OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR) {
            violations.add(String.format("Excursion rate %.1f/hr exceeded %d/hr ASTM F3548 budget",
                    excursionsPerHour, OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR));
            if (resolved == ConformanceStatus.CONFORMANT) {
                resolved = ConformanceStatus.NON_CONFORMING;
                if (conformance.getNonConformingSince() == null) {
                    conformance.setNonConformingSince(now);
                }
            }
        }

        if (totalEval >= MIN_EVALUATED_SECONDS_FOR_RATE_BREACH && rate < OI_MIN_CONFORMANCE_PERCENT) {
            violations.add(String.format("Conformance rate %.1f%% below %.1f%% ASTM F3548 minimum",
                    rate, OI_MIN_CONFORMANCE_PERCENT));
            if (resolved == ConformanceStatus.CONFORMANT) {
                resolved = ConformanceStatus.NON_CONFORMING;
                if (conformance.getNonConformingSince() == null) {
                    conformance.setNonConformingSince(now);
                }
            }
        }

        if (resolved == ConformanceStatus.NON_CONFORMING && conformance.getNonConformingSince() != null) {
            long unrecoveredSec = Math.max(0L,
                    Duration.between(conformance.getNonConformingSince(), now).getSeconds());
            if (unrecoveredSec > MAX_RECOVERABLE_NON_CONFORMING_SEC) {
                resolved = ConformanceStatus.CONTINGENT;
                String timeoutMsg = String.format(
                        "Unrecovered non-conformance lasted %ds (exceeded %ds limit)",
                        unrecoveredSec, MAX_RECOVERABLE_NON_CONFORMING_SEC);
                violations.add(timeoutMsg);
                if (markEmergencyReported(flight.getId(), "conformance_timeout")) {
                    emergencyNotices.add(new EmergencyNotice(flight, "conformance_timeout", "critical",
                            timeoutMsg, effectiveTelemetry,
                            Map.of("nonConformingSeconds", unrecoveredSec)));
                }
            }
        }

        if (resolved == ConformanceStatus.CONFORMANT) {
            conformance.setNonConformingSince(null);
            conformance.setCurrentExcursionStartedAt(null);
        }

        conformance.setViolations(violations.isEmpty() ? null : new ArrayList<>(violations));
        return resolved;
    }

    private double updateConformanceRate(FlightConformance conformance, long totalEval, long totalNonConf) {
        double rate;
        if (totalEval <= 0L) {
            rate = conformance.getConformanceRatePct() != null ? conformance.getConformanceRatePct() : 100.0;
        } else {
            long compliantSec = Math.max(0L, totalEval - totalNonConf);
            rate = Math.round(((double) compliantSec / (double) totalEval) * 1000.0) / 10.0;
        }
        conformance.setConformanceRatePct(rate);
        return rate;
    }

    private List<List<Double>> extractRouteCoordinates(GeoJsonLineString plannedRoute) {
        if (plannedRoute == null || plannedRoute.coordinates() == null) {
            return List.of();
        }
        return plannedRoute.coordinates();
    }

    private static double calculateHaversineDistance(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_M * c;
    }

    private static double calculateBearing(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double deltaLambda = Math.toRadians(lon2 - lon1);

        double y = Math.sin(deltaLambda) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda);
        double theta = Math.atan2(y, x);
        return (Math.toDegrees(theta) + 360.0) % 360.0;
    }

    private double computeEffectiveVerticalErrorM(
            Flight flight,
            Double currentAlt,
            boolean isTakeoffOrLandingPhase,
            CrossTrackResult result,
            double altitudeBufferM) {
        String flightId = flight != null ? flight.getId() : null;
        if (flightId == null || currentAlt == null) {
            return result.verticalErrorM();
        }
        AltitudeOverrideState override = commandedAltitudeOverrides.get(flightId);
        if (override == null) {
            return result.verticalErrorM();
        }
        if (override.expiresAt() != null && Instant.now().isAfter(override.expiresAt())) {
            commandedAltitudeOverrides.remove(flightId, override);
            return result.verticalErrorM();
        }
        if (override.expiresAt() != null && result.verticalErrorM() <= altitudeBufferM) {
            commandedAltitudeOverrides.remove(flightId, override);
            return result.verticalErrorM();
        }
        if (!isTakeoffOrLandingPhase && currentAlt < minSafeAltitudeM) {
            return result.verticalErrorM();
        }
        if (flight.getMaxAltitudeM() != null && flight.getMaxAltitudeM() > 0.0
                && currentAlt > flight.getMaxAltitudeM() + altitudeBufferM) {
            return result.verticalErrorM();
        }
        double effectiveTargetAlt = override.targetAltitudeM();
        if (!isTakeoffOrLandingPhase) {
            effectiveTargetAlt = Math.max(minSafeAltitudeM, effectiveTargetAlt);
        }
        if (flight.getMaxAltitudeM() != null && flight.getMaxAltitudeM() > 0.0) {
            effectiveTargetAlt = Math.min(flight.getMaxAltitudeM(), effectiveTargetAlt);
        }
        double lowBand = Math.min(result.expectedAltitudeM(), effectiveTargetAlt);
        double highBand = Math.max(result.expectedAltitudeM(), effectiveTargetAlt);
        if (currentAlt >= lowBand && currentAlt <= highBand) {
            return 0.0;
        }
        double bandDist = currentAlt < lowBand ? (lowBand - currentAlt) : (currentAlt - highBand);
        return Math.min(result.verticalErrorM(), bandDist);
    }

    private static CrossTrackResult calculateCrossTrackError(
            double pLat, double pLon, double pAlt,
            List<List<Double>> coordinates, Double cruisingAltitude) {
        if (coordinates == null || coordinates.isEmpty()) {
            return new CrossTrackResult(0.0, 0.0, pAlt);
        }

        if (coordinates.size() == 1) {
            List<Double> c = coordinates.getFirst();
            double wLon = c.get(0);
            double wLat = c.get(1);
            double wAlt = c.size() >= 3 ? c.get(2) : (cruisingAltitude != null ? cruisingAltitude : 50.0);
            double dist = calculateHaversineDistance(wLat, wLon, pLat, pLon);
            double vError = Math.abs(pAlt - wAlt);
            return new CrossTrackResult(dist, vError, wAlt);
        }

        double minDistance = Double.MAX_VALUE;
        double correspondingVerticalError = 0.0;
        double correspondingExpectedAlt = cruisingAltitude != null ? cruisingAltitude : 50.0;
        double best3dError = Double.MAX_VALUE;

        for (int i = 0; i < coordinates.size() - 1; i++) {
            List<Double> c1 = coordinates.get(i);
            List<Double> c2 = coordinates.get(i + 1);

            double w1Lon = c1.get(0);
            double w1Lat = c1.get(1);
            double w1Alt = c1.size() >= 3 ? c1.get(2) : (cruisingAltitude != null ? cruisingAltitude : 50.0);

            double w2Lon = c2.get(0);
            double w2Lat = c2.get(1);
            double w2Alt = c2.size() >= 3 ? c2.get(2) : (cruisingAltitude != null ? cruisingAltitude : 50.0);

            double d12 = calculateHaversineDistance(w1Lat, w1Lon, w2Lat, w2Lon);
            double d13 = calculateHaversineDistance(w1Lat, w1Lon, pLat, pLon);

            double brg12 = calculateBearing(w1Lat, w1Lon, w2Lat, w2Lon);
            double brg13 = calculateBearing(w1Lat, w1Lon, pLat, pLon);

            double delta13 = d13 / EARTH_RADIUS_M;
            double theta13 = Math.toRadians(brg13);
            double theta12 = Math.toRadians(brg12);

            double sinDxt = Math.sin(delta13) * Math.sin(theta13 - theta12);
            sinDxt = Math.max(-1.0, Math.min(1.0, sinDxt));
            double dxt = Math.abs(Math.asin(sinDxt)) * EARTH_RADIUS_M;

            double cosDxt = Math.cos(dxt / EARTH_RADIUS_M);
            double cosDat = (cosDxt != 0) ? Math.cos(delta13) / cosDxt : 0;
            cosDat = Math.max(-1.0, Math.min(1.0, cosDat));
            double dat = Math.acos(cosDat) * EARTH_RADIUS_M;

            double distanceToSegment;
            double segVerticalError;
            double segExpectedAlt;
            if (d12 <= 2.0) {
                distanceToSegment = Math.min(d13, calculateHaversineDistance(w2Lat, w2Lon, pLat, pLon));
                double minSegAlt = Math.min(w1Alt, w2Alt);
                double maxSegAlt = Math.max(w1Alt, w2Alt);
                segVerticalError = pAlt < minSegAlt ? (minSegAlt - pAlt) : (pAlt > maxSegAlt ? (pAlt - maxSegAlt) : 0.0);
                segExpectedAlt = Math.max(minSegAlt, Math.min(maxSegAlt, pAlt));
            } else {
                double fractionOnSegment;
                double distToEnd = calculateHaversineDistance(w2Lat, w2Lon, pLat, pLon);
                boolean isBehindStart = Math.cos(theta13 - theta12) < 0.0;
                if (isBehindStart) {
                    distanceToSegment = d13;
                    fractionOnSegment = 0.0;
                } else if (dat > d12) {
                    distanceToSegment = distToEnd;
                    fractionOnSegment = 1.0;
                } else {
                    distanceToSegment = dxt;
                    fractionOnSegment = dat / d12;
                }
                if (Math.abs(w2Alt - w1Alt) > 1.0) {
                    boolean isClimbingSeg = w2Alt > w1Alt;
                    boolean inTransitionEnvelope = (!isBehindStart && dat <= d12)
                            || (isClimbingSeg && isBehindStart && d13 <= 15.0)
                            || (!isClimbingSeg && dat > d12 && distToEnd <= 15.0);
                    if (inTransitionEnvelope) {
                        double minSegAlt = Math.min(w1Alt, w2Alt);
                        double maxSegAlt = Math.max(w1Alt, w2Alt);
                        segVerticalError = pAlt < minSegAlt ? (minSegAlt - pAlt)
                                : (pAlt > maxSegAlt ? (pAlt - maxSegAlt) : 0.0);
                        segExpectedAlt = Math.max(minSegAlt, Math.min(maxSegAlt, pAlt));
                    } else {
                        segExpectedAlt = w1Alt + fractionOnSegment * (w2Alt - w1Alt);
                        segVerticalError = Math.abs(pAlt - segExpectedAlt);
                    }
                } else {
                    segExpectedAlt = w1Alt + fractionOnSegment * (w2Alt - w1Alt);
                    segVerticalError = Math.abs(pAlt - segExpectedAlt);
                }
            }

            double seg3dError = Math.hypot(distanceToSegment, segVerticalError);
            if (seg3dError + 1e-6 < best3dError
                    || (Math.abs(seg3dError - best3dError) <= 1e-6 && distanceToSegment < minDistance)) {
                best3dError = seg3dError;
                minDistance = distanceToSegment;
                correspondingVerticalError = segVerticalError;
                correspondingExpectedAlt = segExpectedAlt;
            }
        }

        return new CrossTrackResult(minDistance, correspondingVerticalError, correspondingExpectedAlt);
    }

    record CrossTrackResult(double crossTrackDistanceM, double verticalErrorM, double expectedAltitudeM) {
    }

    private record ConflictNotice(Flight flight, FlightConformance conformance, TelemetryBriefVm telemetry,
            String message, String conflictType, String alertType) {
    }

    private record EmergencyNotice(Flight flight, String emergencyType, String severity, String message,
            TelemetryBriefVm telemetry, Map<String, Object> detectionData) {
    }

    private record EvaluationOutcome(Flight flight, FlightConformance conformance,
            List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices,
            Integer reachedWaypointIndex, boolean waitForConfirmation, boolean recoveredToConformant) {
        EvaluationOutcome(Flight flight, FlightConformance conformance,
                List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices,
                Integer reachedWaypointIndex) {
            this(flight, conformance, conflictNotices, emergencyNotices, reachedWaypointIndex, false, false);
        }
    }
}
