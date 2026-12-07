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
import com.utm.flight.service.client.HubClientService;
import com.utm.flight.service.client.TelemetryClientService;
import com.utm.flight.viewmodel.client.HubBriefVm;
import com.utm.flight.viewmodel.client.TelemetryBriefVm;
import com.utm.flight.viewmodel.flight.FlightAbortVm;
import com.utm.flight.viewmodel.flight.FlightConformanceVm;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@Slf4j
public class FlightConformanceServiceImpl implements FlightConformanceService {

    private static final double EARTH_RADIUS_M = 6371000.0;
    private static final double METERS_PER_DEG_LAT = EARTH_RADIUS_M * Math.PI / 180.0;
    private static final long DEFAULT_TELEMETRY_TIMEOUT_NON_CONFORMING_SEC = 10L;
    private static final long DEFAULT_TELEMETRY_TIMEOUT_CONTINGENT_SEC = 25L;
    private static final double DEFAULT_MIN_SAFE_ALTITUDE_M = 25.0;
    private static final double VERTICAL_CONTINGENT_THRESHOLD_M = 35.0;
    private static final double VERTICAL_EMERGENCY_THRESHOLD_M = 50.0;
    private static final double WAYPOINT_REACHED_THRESHOLD_M = 35.0;
    private static final int WAYPOINT_FORWARD_LOOKAHEAD = 3;
    private static final double HYSTERESIS_CLEAR_RATIO = 0.85;
    private static final double DEFAULT_CORRIDOR_RADIUS_M = 15.0;
    private static final double DEFAULT_ALTITUDE_BUFFER_M = 10.0;
    private static final double OI_MIN_CONFORMANCE_PERCENT = 95.0;
    private static final long OI_MAX_DURATION_PER_EXCURSION_SEC = 10L;
    private static final int OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR = 18;
    private static final long EXCURSION_WINDOW_SECONDS = 3600L;
    private static final long MAX_RECOVERABLE_NON_CONFORMING_SEC = 60L;
    private static final double TIME_SYNC_MAX_DIFFERENTIAL_SEC = 5.0;
    private static final long MIN_EVALUATED_SECONDS_FOR_RATE_BREACH = 20L;
    private static final long MAX_EVAL_DELTA_SEC = 300L;
    private static final long DEFAULT_CONTINGENCY_TRANSITION_GRACE_SEC = 15L;
    private static final double CONTINGENCY_TRANSITION_ARC_BUFFER_M = 60.0;
    private static final double AIRBORNE_LIFTOFF_ALT_M = 3.0;
    private static final double TOUCHDOWN_MAX_ALT_AGL_M = 1.5;
    private static final double TOUCHDOWN_MAX_GROUND_SPEED_MPS = 0.5;
    private static final double TOUCHDOWN_MAX_VERT_SPEED_MPS = 0.5;
    private static final long DEFAULT_TOUCHDOWN_CONFIRM_SEC = 4L;
    private static final double HUB_TOUCHDOWN_RADIUS_M = 100.0;
    private static final long RESTART_TOUCHDOWN_MIN_FLIGHT_AGE_SEC = 20L;

    @Value("${utm.conformance.telemetry-warning-timeout-sec:10}")
    private long telemetryTimeoutNonConformingSec = DEFAULT_TELEMETRY_TIMEOUT_NON_CONFORMING_SEC;

    @Value("${utm.conformance.telemetry-contingent-timeout-sec:25}")
    private long telemetryTimeoutContingentSec = DEFAULT_TELEMETRY_TIMEOUT_CONTINGENT_SEC;

    @Value("${utm.conformance.min-safe-altitude-m:25.0}")
    private double minSafeAltitudeM = DEFAULT_MIN_SAFE_ALTITUDE_M;

    private long contingencyTransitionGraceSec = DEFAULT_CONTINGENCY_TRANSITION_GRACE_SEC;
    private long touchdownConfirmSec = DEFAULT_TOUCHDOWN_CONFIRM_SEC;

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
    private final Map<String, Instant> contingencyTransitionGraceUntil = new ConcurrentHashMap<>();
    private final Map<String, CompiledRoute> compiledRoutes = new ConcurrentHashMap<>();
    private final Map<String, Integer> lastMatchedSegmentIndex = new ConcurrentHashMap<>();
    private final Map<String, BreachHysteresisState> breachHysteresisStates = new ConcurrentHashMap<>();
    private final Map<String, ExcursionWindow> excursionWindows = new ConcurrentHashMap<>();
    private final Set<String> airborneObservedFlights = ConcurrentHashMap.newKeySet();
    private final Map<String, Instant> externalTouchdownSince = new ConcurrentHashMap<>();
    private final Set<String> landingCompletionInFlight = ConcurrentHashMap.newKeySet();
    private final ExecutorService notificationExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @Autowired(required = false)
    private ObjectProvider<FlightService> flightServiceProvider;

    @Autowired(required = false)
    private HubClientService hubClientService;

    private FlightService directFlightService;

    void setFlightService(FlightService flightService) {
        this.directFlightService = flightService;
    }

    void setHubClientService(HubClientService hubClientService) {
        this.hubClientService = hubClientService;
    }

    void setContingencyTransitionGraceSeconds(long graceSeconds) {
        this.contingencyTransitionGraceSec = Math.max(0L, graceSeconds);
    }

    void setTouchdownConfirmSeconds(long confirmSeconds) {
        this.touchdownConfirmSec = Math.max(0L, confirmSeconds);
    }

    @PreDestroy
    void shutdownNotificationExecutor() {
        notificationExecutor.shutdown();
    }

    private record AltitudeOverrideState(double targetAltitudeM, Instant expiresAt) {
    }

    private record BreachHysteresisState(boolean lateralBreached, boolean verticalBreached) {
    }

    private static final class ExcursionWindow {
        private final Deque<Instant> recentTimestamps = new ArrayDeque<>();
        private int trackedCount;

        synchronized void record(Instant now) {
            recentTimestamps.addLast(now);
            trackedCount++;
        }

        synchronized double computeRollingRatePerHour(Instant now, int persistedExcursionCount, long totalEvalSec) {
            Instant cutoff = now.minusSeconds(EXCURSION_WINDOW_SECONDS);
            while (!recentTimestamps.isEmpty() && recentTimestamps.peekFirst().isBefore(cutoff)) {
                recentTimestamps.removeFirst();
            }
            int untracked = Math.max(0, persistedExcursionCount - trackedCount);
            if (untracked == 0) {
                return recentTimestamps.size();
            }
            double flightHours = Math.max(1.0, totalEvalSec / 3600.0);
            return recentTimestamps.size() + (untracked / flightHours);
        }
    }

    private record RouteFingerprint(long hash1, long hash2, int pointCount, long cruiseAltBits) {
    }

    private record EnuSegment(
            double x1, double y1, double z1,
            double x2, double y2, double z2,
            double dx, double dy, double dz,
            double len2d, double invLen2dSq,
            double minX, double maxX, double minY, double maxY,
            boolean verticalShaft,
            boolean terminalVtolRamp
    ) {
    }

    private record CompiledRoute(
            RouteFingerprint fingerprint,
            double refLat,
            double refLon,
            double metersPerDegLon,
            double defaultAlt,
            double[] ptX,
            double[] ptY,
            double[] ptZ,
            EnuSegment[] segments,
            double[] suffixDist
    ) {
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
            contingencyTransitionGraceUntil.clear();
            compiledRoutes.clear();
            lastMatchedSegmentIndex.clear();
            breachHysteresisStates.clear();
            excursionWindows.clear();
            airborneObservedFlights.clear();
            externalTouchdownSince.clear();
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
        contingencyTransitionGraceUntil.keySet().retainAll(activeIds);
        compiledRoutes.keySet().retainAll(activeIds);
        lastMatchedSegmentIndex.keySet().retainAll(activeIds);
        breachHysteresisStates.keySet().retainAll(activeIds);
        excursionWindows.keySet().retainAll(activeIds);
        airborneObservedFlights.retainAll(activeIds);
        externalTouchdownSince.keySet().retainAll(activeIds);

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
                    dispatchPostTxNotificationsAsync(outcome);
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
            String key = flightId.trim();
            contingencyCorridors.put(key, List.copyOf(sanitized));
            if (contingencyTransitionGraceSec > 0L) {
                contingencyTransitionGraceUntil.put(key, Instant.now().plusSeconds(contingencyTransitionGraceSec));
            } else {
                contingencyTransitionGraceUntil.remove(key);
            }
            breachHysteresisStates.remove(key);
            compiledRoutes.remove(key);
            lastMatchedSegmentIndex.remove(key);
        }
    }

    @Override
    public void clearContingencyCorridor(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        String key = flightId.trim();
        contingencyCorridors.remove(key);
        contingencyTransitionGraceUntil.remove(key);
        breachHysteresisStates.remove(key);
        compiledRoutes.remove(key);
        lastMatchedSegmentIndex.remove(key);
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
            recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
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
            recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, ridEmergencyViolations);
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
        boolean isOnGroundStatus = "GROUND".equals(normalizedOpStatus);
        boolean isTakeoffOrLandingPhase = isOnGroundStatus
                || "TAKEOFF".equals(modeUpper)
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
                recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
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
        if (battery != null && battery <= 10.0) {
            String msg = String.format(
                    "Critical battery depletion: %.1f%%! Immediate failsafe landing or RTH required", battery);
            recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
            transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg,
                    effectiveTelemetry, null, null, conflictNotices);
            if (markEmergencyReported(flight.getId(), "battery_critical")) {
                emergencyNotices.add(new EmergencyNotice(flight, "battery_critical", "critical", msg, effectiveTelemetry,
                        Map.of("batteryPercentage", battery)));
            }
            updateFlightStatusAndSave(flight, conformance);
            FlightConformance saved = conformanceRepository.save(conformance);
            return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices, null);
        }

        List<List<Double>> activeContingency = resolveActiveContingencyCorridor(flight);
        boolean executingDivergenceCorridor = flight.getStatus() == FlightStatus.DIVERTED
                && activeContingency != null && activeContingency.size() >= 2;
        boolean isLowBattery = !executingDivergenceCorridor && battery != null && battery <= 20.0;

        boolean isRidFailure = "REMOTE_ID_SYSTEM_FAILURE".equals(normalizedOpStatus);
        boolean isTimeSyncBreached = telemetry.isExternalSource()
                && rawDriftSec != null
                && rawDriftSec > TIME_SYNC_MAX_DIFFERENTIAL_SEC;
        boolean isScheduleOverrun = isAirborneBeyondSchedule(flight, normalizedOpStatus, modeUpper, effectiveAlt, now);

        if (telemetry.latitude() == null || telemetry.longitude() == null || effectiveAlt == null) {
            List<String> nonSpatialViolations = new ArrayList<>();
            appendRegulatoryViolations(nonSpatialViolations, isRidFailure, isTimeSyncBreached, rawDriftSec,
                    !executingDivergenceCorridor && isScheduleOverrun);
            if (isLowBattery) {
                String lowBatMsg = String.format("Low battery level: %.1f%%. Return to base recommended", battery);
                nonSpatialViolations.add(lowBatMsg);
                if (markEmergencyReported(flight.getId(), "battery_low")) {
                    emergencyNotices.add(new EmergencyNotice(flight, "battery_low", "warning", lowBatMsg,
                            effectiveTelemetry, Map.of("batteryPercentage", battery)));
                }
            }
            if (!nonSpatialViolations.isEmpty()) {
                ConformanceStatus candidateStatus = ConformanceStatus.NON_CONFORMING;
                ConformanceStatus finalStatus = resolveRecoverableTimeoutAndSla(
                        flight, conformance, candidateStatus, nonSpatialViolations,
                        evalDeltaSec, now, effectiveTelemetry, emergencyNotices);
                String summary = String.join("; ", nonSpatialViolations);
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
        List<List<Double>> corridorCoordinates = executingDivergenceCorridor
                ? activeContingency
                : routeCoordinates;
        Double cruisingAltitude = flight.getCruisingAltitudeM();

        double corridorRadiusM = conformance.getCorridorRadiusM() != null && conformance.getCorridorRadiusM() > 0.0
                ? conformance.getCorridorRadiusM()
                : DEFAULT_CORRIDOR_RADIUS_M;
        double altitudeBufferM = conformance.getAltitudeBufferM() != null && conformance.getAltitudeBufferM() > 0.0
                ? conformance.getAltitudeBufferM()
                : DEFAULT_ALTITUDE_BUFFER_M;

        ReachedWaypointInfo reachedInfo = flight.getStatus() == FlightStatus.DIVERTED
                ? null
                : detectReachedWaypoint(flight, telemetry.latitude(), telemetry.longitude(), routeCoordinates);
        reachedWaypointIdx = reachedInfo != null ? reachedInfo.waypointSequence() : null;
        boolean holdForConfirmation = reachedInfo != null && reachedInfo.waitForConfirmation();

        CrossTrackResult result = calculateCrossTrackError(
                flight.getId(),
                telemetry.latitude(),
                telemetry.longitude(),
                effectiveAlt,
                corridorCoordinates,
                cruisingAltitude,
                corridorRadiusM,
                altitudeBufferM);

        // Per JARUS SORA v2.5 (Operational Volume) and ASTM F3548-21 (volume adjustment during contingency),
        // an aircraft decelerating and turning from plannedRoute onto a newly issued contingencyRoute remains
        // conformant while inside either approved corridor or the bounded physical turn-around envelope.
        boolean inContingencyTransition = executingDivergenceCorridor && isInContingencyTransitionGrace(flight.getId());
        if (inContingencyTransition && !routeCoordinates.isEmpty() && result.crossTrackDistanceM() > corridorRadiusM) {
            CrossTrackResult plannedResult = calculateCrossTrackError(
                    null,
                    telemetry.latitude(),
                    telemetry.longitude(),
                    effectiveAlt,
                    routeCoordinates,
                    cruisingAltitude,
                    corridorRadiusM,
                    altitudeBufferM);
            if (plannedResult.crossTrackDistanceM() < result.crossTrackDistanceM()) {
                result = plannedResult;
            }
        }

        double effectiveVerticalErrorM = computeEffectiveVerticalErrorM(
                flight, effectiveAlt, isTakeoffOrLandingPhase, result, altitudeBufferM);

        conformance.setCrossTrackErrorM(Math.round(result.crossTrackDistanceM() * 10.0) / 10.0);
        conformance.setVerticalErrorM(Math.round(effectiveVerticalErrorM * 10.0) / 10.0);

        boolean hadPreviousTrajectoryViolations = conformance.getViolations() != null
                && !conformance.getViolations().isEmpty();

        BreachHysteresisState prevBreach = flight.getId() != null ? breachHysteresisStates.get(flight.getId()) : null;
        boolean prevLateralBreached = prevBreach != null && prevBreach.lateralBreached();
        boolean prevVerticalBreached = prevBreach != null && prevBreach.verticalBreached();
        double lateralLimitM = prevLateralBreached ? (corridorRadiusM * HYSTERESIS_CLEAR_RATIO) : corridorRadiusM;
        double verticalLimitM = prevVerticalBreached ? (altitudeBufferM * HYSTERESIS_CLEAR_RATIO) : altitudeBufferM;

        double lateralContingentThresholdM = Math.max(2.0 * corridorRadiusM, corridorRadiusM + 15.0);
        double lateralEmergencyThresholdM = Math.max(3.0 * corridorRadiusM, corridorRadiusM + 35.0);
        if (inContingencyTransition) {
            lateralLimitM = Math.max(lateralLimitM, CONTINGENCY_TRANSITION_ARC_BUFFER_M);
            lateralContingentThresholdM = Math.max(lateralContingentThresholdM, CONTINGENCY_TRANSITION_ARC_BUFFER_M * 1.5);
            lateralEmergencyThresholdM = Math.max(lateralEmergencyThresholdM, CONTINGENCY_TRANSITION_ARC_BUFFER_M * 2.0);
        }
        double verticalContingentThresholdM = Math.max(VERTICAL_CONTINGENT_THRESHOLD_M, 2.0 * altitudeBufferM);
        double verticalEmergencyThresholdM = Math.max(VERTICAL_EMERGENCY_THRESHOLD_M, 3.0 * altitudeBufferM);

        List<String> violations = new ArrayList<>();
        boolean isLateralBreached = result.crossTrackDistanceM() > lateralLimitM;
        boolean isPlannedTerminalRamp = !isLateralBreached
                && result.expectedAltitudeM() < minSafeAltitudeM
                && result.verticalErrorM() <= 2.0;
        boolean isFloorBreached = !isTakeoffOrLandingPhase && !isPlannedTerminalRamp && effectiveAlt < minSafeAltitudeM;
        Double maxAuthorizedAlt = flight.getMaxAltitudeM() != null && flight.getMaxAltitudeM() > 0.0
                ? flight.getMaxAltitudeM()
                : null;
        boolean isCeilingBreached = maxAuthorizedAlt != null
                && effectiveAlt > maxAuthorizedAlt + altitudeBufferM;
        boolean isVerticalBreached = !isCommandedVerticalPhase
                && effectiveVerticalErrorM > verticalLimitM;
        boolean anyVerticalBreach = isVerticalBreached || isFloorBreached || isCeilingBreached;
        boolean severeVerticalBreach = isFloorBreached
                || isCeilingBreached
                || (!isCommandedVerticalPhase && effectiveVerticalErrorM > verticalContingentThresholdM);

        if (flight.getId() != null) {
            if (isLateralBreached || isVerticalBreached) {
                breachHysteresisStates.put(flight.getId(), new BreachHysteresisState(isLateralBreached, isVerticalBreached));
            } else {
                breachHysteresisStates.remove(flight.getId());
            }
        }

        if (isLateralBreached) {
            violations.add(String.format("Cross-track deviation %.1fm exceeds corridor radius %.1fm",
                    result.crossTrackDistanceM(), corridorRadiusM));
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
                    effectiveVerticalErrorM, altitudeBufferM));
        }
        appendRegulatoryViolations(violations, isRidFailure, isTimeSyncBreached, rawDriftSec,
                !executingDivergenceCorridor && isScheduleOverrun);

        boolean hasTrajectoryBreach = isLateralBreached || anyVerticalBreach;
        if (isLowBattery) {
            String lowBatMsg = String.format("Low battery level: %.1f%%. Return to base recommended", battery);
            violations.add(lowBatMsg);
            if (markEmergencyReported(flight.getId(), "battery_low")) {
                emergencyNotices.add(new EmergencyNotice(flight, "battery_low", "warning", lowBatMsg,
                        effectiveTelemetry, Map.of("batteryPercentage", battery)));
            }
        }

        ConformanceStatus tentativeStatus;
        if (result.crossTrackDistanceM() > lateralContingentThresholdM || severeVerticalBreach
                || (isLateralBreached && anyVerticalBreach)) {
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
                    && effectiveVerticalErrorM > verticalEmergencyThresholdM;
            if ((result.crossTrackDistanceM() > lateralEmergencyThresholdM || criticalFloorBreach || criticalVerticalBreach)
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

        ExternalLandingCompletion landingCompletion = evaluateExternalTouchdownCompletion(
                flight, conformance, telemetry, normalizedOpStatus, modeUpper, effectiveAlt,
                routeCoordinates, activeContingency, now);

        updateFlightStatusAndSave(flight, conformance);
        FlightConformance saved = conformanceRepository.save(conformance);
        return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices,
                reachedWaypointIdx, holdForConfirmation, recoveredToConformant, landingCompletion);
    }

    private void dispatchPostTxNotificationsAsync(EvaluationOutcome outcome) {
        SecurityContext callerContext = SecurityContextHolder.getContext();
        String flightId = outcome.flight() != null ? outcome.flight().getId() : null;
        try {
            notificationExecutor.execute(() -> {
                SecurityContext previous = SecurityContextHolder.getContext();
                try {
                    if (callerContext != null) SecurityContextHolder.setContext(callerContext);
                    else SecurityContextHolder.clearContext();
                    dispatchPostTxNotifications(outcome);
                } catch (Exception ex) {
                    log.warn("Async conformance post-TX notification failed for flight '{}': {}", flightId, ex.getMessage());
                } finally {
                    if (previous == null || previous.getAuthentication() == null) SecurityContextHolder.clearContext();
                    else SecurityContextHolder.setContext(previous);
                }
            });
        } catch (Exception ex) {
            log.warn("Failed to schedule async conformance notification for flight '{}': {}", flightId, ex.getMessage());
        }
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
        if (outcome.landingCompletion() != null) {
            finalizeExternalLanding(outcome.landingCompletion());
        }
    }

    private boolean isInContingencyTransitionGrace(String flightId) {
        if (flightId == null) {
            return false;
        }
        Instant graceUntil = contingencyTransitionGraceUntil.get(flightId);
        if (graceUntil == null) {
            return false;
        }
        if (Instant.now().isBefore(graceUntil)) {
            return true;
        }
        contingencyTransitionGraceUntil.remove(flightId, graceUntil);
        return false;
    }

    private ExternalLandingCompletion evaluateExternalTouchdownCompletion(
            Flight flight,
            FlightConformance conformance,
            TelemetryBriefVm telemetry,
            String normalizedOpStatus,
            String modeUpper,
            Double effectiveAlt,
            List<List<Double>> plannedCoords,
            List<List<Double>> contingencyCoords,
            ZonedDateTime now) {
        if (flight == null || flight.getId() == null || telemetry == null || !telemetry.isExternalSource()) {
            return null;
        }
        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            return null;
        }
        String flightId = flight.getId();
        boolean isAirborneNow = (effectiveAlt != null && effectiveAlt >= AIRBORNE_LIFTOFF_ALT_M)
                || "AIRBORNE".equals(normalizedOpStatus);
        if (isAirborneNow) {
            airborneObservedFlights.add(flightId);
            externalTouchdownSince.remove(flightId);
            return null;
        }

        boolean looksLanded = isExternalTouchdownSample(
                normalizedOpStatus, modeUpper, effectiveAlt, telemetry.speed(), telemetry.verticalSpeed());
        if (!looksLanded) {
            externalTouchdownSince.remove(flightId);
            return null;
        }

        boolean previouslyAirborne = airborneObservedFlights.contains(flightId)
                || isPostRestartLandedFlight(flight, conformance, telemetry, plannedCoords, now);
        if (!previouslyAirborne) {
            return null;
        }

        Instant nowInstant = now.toInstant();
        Instant firstTouchdown = externalTouchdownSince.computeIfAbsent(flightId, k -> nowInstant);
        long landedSec = Math.max(0L, Duration.between(firstTouchdown, nowInstant).getSeconds());
        if (landedSec < touchdownConfirmSec) {
            return null;
        }

        return new ExternalLandingCompletion(
                flightId,
                flight.getStatus(),
                flight.getDepartureHubId(),
                flight.getArrivalHubId(),
                telemetry.latitude(),
                telemetry.longitude(),
                plannedCoords,
                contingencyCoords);
    }

    private boolean isExternalTouchdownSample(
            String normalizedOpStatus,
            String modeUpper,
            Double effectiveAlt,
            Double speedMps,
            Double verticalSpeedMps) {
        if (effectiveAlt == null || effectiveAlt > TOUCHDOWN_MAX_ALT_AGL_M) {
            return false;
        }
        if (speedMps != null && Math.abs(speedMps) > TOUCHDOWN_MAX_GROUND_SPEED_MPS) {
            return false;
        }
        if (verticalSpeedMps != null && Math.abs(verticalSpeedMps) > TOUCHDOWN_MAX_VERT_SPEED_MPS) {
            return false;
        }
        return "GROUND".equals(normalizedOpStatus)
                || "LANDED".equals(modeUpper)
                || "STANDBY".equals(modeUpper)
                || "AUTO_READY".equals(modeUpper)
                || "DISARMED".equals(modeUpper)
                || effectiveAlt <= 0.5;
    }

    private boolean isPostRestartLandedFlight(
            Flight flight,
            FlightConformance conformance,
            TelemetryBriefVm telemetry,
            List<List<Double>> plannedCoords,
            ZonedDateTime now) {
        if (flight.getActualDeparture() == null) {
            return false;
        }
        long elapsedSinceDepartureSec = Math.max(0L, Duration.between(flight.getActualDeparture(), now).getSeconds());
        if (elapsedSinceDepartureSec < RESTART_TOUCHDOWN_MIN_FLIGHT_AGE_SEC) {
            return false;
        }
        if (flight.getStatus() == FlightStatus.DIVERTED) {
            return true;
        }
        if (telemetry.latitude() != null && telemetry.longitude() != null
                && plannedCoords != null && plannedCoords.size() >= 2) {
            List<Double> firstPt = plannedCoords.getFirst();
            List<Double> lastPt = plannedCoords.getLast();
            if (lastPt != null && lastPt.size() >= 2 && lastPt.get(0) != null && lastPt.get(1) != null) {
                double distToArrival = haversineMeters(
                        telemetry.latitude(), telemetry.longitude(), lastPt.get(1), lastPt.get(0));
                if (distToArrival <= HUB_TOUCHDOWN_RADIUS_M) {
                    if (firstPt == null || firstPt.size() < 2 || firstPt.get(0) == null || firstPt.get(1) == null) {
                        return true;
                    }
                    double distToDeparture = haversineMeters(
                            telemetry.latitude(), telemetry.longitude(), firstPt.get(1), firstPt.get(0));
                    return distToDeparture > HUB_TOUCHDOWN_RADIUS_M;
                }
            }
        }
        return false;
    }

    private void finalizeExternalLanding(ExternalLandingCompletion completion) {
        FlightService flightService = resolveFlightService();
        if (flightService == null || completion == null || completion.flightId() == null) {
            return;
        }
        String flightId = completion.flightId();
        if (!landingCompletionInFlight.add(flightId)) {
            return;
        }
        try {
            String landingHubId = resolveLandingHubId(completion);
            if (landingHubId != null) {
                flightService.completeFlight(flightId, landingHubId);
                log.info("Auto-completed external flight '{}' upon sustained touchdown at hub '{}'",
                        flightId, landingHubId);
            } else {
                flightService.abortFlight(flightId,
                        new FlightAbortVm("External aircraft completed off-hub landing at ground level"));
                log.warn("Auto-transitioned external flight '{}' to EMERGENCY_LANDING after off-hub touchdown",
                        flightId);
            }
            airborneObservedFlights.remove(flightId);
            externalTouchdownSince.remove(flightId);
        } catch (Exception ex) {
            log.warn("Failed to auto-finalize external landing for flight '{}': {}", flightId, ex.getMessage());
        } finally {
            landingCompletionInFlight.remove(flightId);
        }
    }

    private FlightService resolveFlightService() {
        if (directFlightService != null) {
            return directFlightService;
        }
        return flightServiceProvider != null ? flightServiceProvider.getIfAvailable() : null;
    }

    private String resolveLandingHubId(ExternalLandingCompletion completion) {
        Double lat = completion.latitude();
        Double lon = completion.longitude();
        if (lat == null || lon == null) {
            return completion.status() == FlightStatus.DIVERTED
                    ? completion.departureHubId()
                    : completion.arrivalHubId();
        }
        List<Double> depFallbackPt = completion.plannedCoords() != null && !completion.plannedCoords().isEmpty()
                ? completion.plannedCoords().getFirst()
                : null;
        double distToDep = distanceToHubMeters(lat, lon, completion.departureHubId(), depFallbackPt);

        List<Double> arrivalFallbackPt = completion.plannedCoords() != null && !completion.plannedCoords().isEmpty()
                ? completion.plannedCoords().getLast()
                : null;
        if (completion.status() == FlightStatus.DIVERTED
                && completion.contingencyCoords() != null && !completion.contingencyCoords().isEmpty()) {
            List<Double> contLast = completion.contingencyCoords().getLast();
            if (contLast != null && contLast.size() >= 2 && contLast.get(0) != null && contLast.get(1) != null) {
                boolean contEndsAtDep = depFallbackPt != null && depFallbackPt.size() >= 2
                        && depFallbackPt.get(0) != null && depFallbackPt.get(1) != null
                        && haversineMeters(contLast.get(1), contLast.get(0), depFallbackPt.get(1), depFallbackPt.get(0))
                                <= HUB_TOUCHDOWN_RADIUS_M;
                if (!contEndsAtDep) {
                    arrivalFallbackPt = contLast;
                }
            }
        }
        double distToArr = distanceToHubMeters(lat, lon, completion.arrivalHubId(), arrivalFallbackPt);

        boolean atDep = completion.departureHubId() != null && distToDep <= HUB_TOUCHDOWN_RADIUS_M;
        boolean atArr = completion.arrivalHubId() != null && distToArr <= HUB_TOUCHDOWN_RADIUS_M;

        if (atDep && atArr) {
            if (completion.status() == FlightStatus.DIVERTED) {
                return distToDep <= distToArr ? completion.departureHubId() : completion.arrivalHubId();
            }
            return distToArr <= distToDep ? completion.arrivalHubId() : completion.departureHubId();
        }
        if (completion.status() == FlightStatus.DIVERTED) {
            if (atDep) {
                return completion.departureHubId();
            }
            if (atArr) {
                return completion.arrivalHubId();
            }
        } else {
            if (atArr) {
                return completion.arrivalHubId();
            }
            if (atDep) {
                return completion.departureHubId();
            }
        }
        return null;
    }

    private double distanceToHubMeters(double lat, double lon, String hubId, List<Double> fallbackCoord) {
        if (hubId != null && !hubId.isBlank() && hubClientService != null) {
            try {
                Optional<HubBriefVm> hubOpt = hubClientService.getHubById(hubId.trim());
                if (hubOpt.isPresent() && hubOpt.get().location() != null
                        && hubOpt.get().location().lat() != null && hubOpt.get().location().lng() != null) {
                    return haversineMeters(lat, lon, hubOpt.get().location().lat(), hubOpt.get().location().lng());
                }
            } catch (Exception ex) {
                log.debug("Could not fetch hub {} coordinates during landing check: {}", hubId, ex.getMessage());
            }
        }
        if (fallbackCoord != null && fallbackCoord.size() >= 2
                && fallbackCoord.get(0) != null && fallbackCoord.get(1) != null) {
            return haversineMeters(lat, lon, fallbackCoord.get(1), fallbackCoord.get(0));
        }
        return Double.POSITIVE_INFINITY;
    }

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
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

    private List<List<Double>> resolveActiveContingencyCorridor(Flight flight) {
        if (flight == null || flight.getStatus() != FlightStatus.DIVERTED || flight.getId() == null) {
            return null;
        }
        List<List<Double>> activeContingency = contingencyCorridors.get(flight.getId());
        if (activeContingency == null || activeContingency.size() < 2) {
            List<List<Double>> persistedContingency = extractRouteCoordinates(flight.getContingencyRoute());
            if (persistedContingency.size() >= 2) {
                contingencyCorridors.put(flight.getId(), persistedContingency);
                activeContingency = persistedContingency;
            }
        }
        return activeContingency;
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

        double metersPerDegLon = METERS_PER_DEG_LAT * Math.max(1e-6, Math.cos(Math.toRadians(lat)));

        List<FlightWaypoint> structuredWaypoints = flight.getWaypoints();
        if (structuredWaypoints != null && !structuredWaypoints.isEmpty()) {
            int lastReached = lastReachedWaypointIndex.getOrDefault(flightId, -1);
            int maxIdx = Math.min(structuredWaypoints.size() - 1, lastReached + WAYPOINT_FORWARD_LOOKAHEAD);
            ReachedWaypointInfo newlyReached = null;
            for (int idx = lastReached + 1; idx <= maxIdx; idx++) {
                FlightWaypoint wp = structuredWaypoints.get(idx);
                if (wp == null || wp.latitude() == null || wp.longitude() == null) {
                    continue;
                }
                boolean requiresConfirmation = Boolean.TRUE.equals(wp.waitForConfirmation());
                double dx = (wp.longitude() - lon) * metersPerDegLon;
                double dy = (wp.latitude() - lat) * METERS_PER_DEG_LAT;
                double dist = Math.hypot(dx, dy);
                if (dist <= WAYPOINT_REACHED_THRESHOLD_M) {
                    lastReachedWaypointIndex.put(flightId, idx);
                    int reportedSeq = wp.sequence() != null ? wp.sequence() : (idx + 1);
                    newlyReached = new ReachedWaypointInfo(reportedSeq, requiresConfirmation);
                    if (requiresConfirmation) {
                        return newlyReached;
                    }
                } else if (requiresConfirmation) {
                    break;
                }
            }
            return newlyReached;
        }

        if (routeCoordinates == null || routeCoordinates.size() < 2) {
            return null;
        }
        int lastReached = lastReachedWaypointIndex.getOrDefault(flightId, -1);
        int maxIdx = Math.min(routeCoordinates.size() - 1, lastReached + WAYPOINT_FORWARD_LOOKAHEAD);
        Integer newlyReached = null;
        for (int idx = lastReached + 1; idx <= maxIdx; idx++) {
            List<Double> coord = routeCoordinates.get(idx);
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double dx = (coord.get(0) - lon) * metersPerDegLon;
            double dy = (coord.get(1) - lat) * METERS_PER_DEG_LAT;
            double dist = Math.hypot(dx, dy);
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
                recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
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
            String flightId,
            FlightConformance conformance,
            ConformanceStatus status,
            ZonedDateTime now) {
        if (conformance.getCurrentExcursionStartedAt() == null) {
            conformance.setCurrentExcursionStartedAt(now);
            int prevCount = conformance.getExcursionCount() != null ? conformance.getExcursionCount() : 0;
            conformance.setExcursionCount(prevCount + 1);
            if (flightId != null) {
                excursionWindows.computeIfAbsent(flightId, k -> new ExcursionWindow()).record(now.toInstant());
            }
        }
        if (status == ConformanceStatus.NON_CONFORMING && conformance.getNonConformingSince() == null) {
            conformance.setNonConformingSince(now);
        }
    }

    private void recordNonNominalSla(
            String flightId,
            FlightConformance conformance,
            ConformanceStatus status,
            long evalDeltaSec,
            ZonedDateTime now,
            List<String> violations) {
        beginExcursionIfNeeded(flightId, conformance, status, now);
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
        String flightId = flight != null ? flight.getId() : null;
        ConformanceStatus resolved = tentativeStatus;
        boolean activelyNonNominal = tentativeStatus == ConformanceStatus.NON_CONFORMING
                || tentativeStatus == ConformanceStatus.CONTINGENT;
        if (activelyNonNominal) {
            beginExcursionIfNeeded(flightId, conformance, resolved, now);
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
        long totalNonConf = prevNonConf + (activelyNonNominal ? evalDeltaSec : 0L);
        conformance.setTotalEvaluatedSeconds(totalEval);
        conformance.setTotalNonConformingSeconds(totalNonConf);
        double rate = updateConformanceRate(conformance, totalEval, totalNonConf);

        int excursionCount = conformance.getExcursionCount() != null ? conformance.getExcursionCount() : 0;
        ExcursionWindow window = flightId != null ? excursionWindows.get(flightId) : null;
        double excursionsPerHour = window != null
                ? window.computeRollingRatePerHour(now.toInstant(), excursionCount, totalEval)
                : (excursionCount / Math.max(1.0, totalEval / 3600.0));
        boolean excursionRateExceeded = excursionsPerHour > OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR;
        if (excursionRateExceeded) {
            violations.add(String.format("Excursion rate %.1f/hr exceeded %d/hr ASTM F3548 budget",
                    excursionsPerHour, OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR));
            if (resolved == ConformanceStatus.CONFORMANT) {
                resolved = ConformanceStatus.NON_CONFORMING;
                if (conformance.getNonConformingSince() == null) {
                    conformance.setNonConformingSince(now);
                }
            }
        }

        boolean rateBelowMinimum = totalEval >= MIN_EVALUATED_SECONDS_FOR_RATE_BREACH
                && rate < OI_MIN_CONFORMANCE_PERCENT;
        if (rateBelowMinimum) {
            violations.add(String.format("Conformance rate %.1f%% below %.1f%% ASTM F3548 minimum",
                    rate, OI_MIN_CONFORMANCE_PERCENT));
            if (resolved == ConformanceStatus.CONFORMANT) {
                resolved = ConformanceStatus.NON_CONFORMING;
            }
        }

        // Only enforce the 60s recoverable-to-CONTINGENT timer while actively off-corridor or breaching excursion budget;
        // an on-corridor drone recovering its historical cumulative >=95% ratio must not deadlock into CONTINGENT.
        boolean enforceRecoverableTimeout = activelyNonNominal || excursionRateExceeded;
        if (resolved == ConformanceStatus.NON_CONFORMING
                && enforceRecoverableTimeout
                && conformance.getNonConformingSince() != null) {
            long unrecoveredSec = Math.max(0L,
                    Duration.between(conformance.getNonConformingSince(), now).getSeconds());
            if (unrecoveredSec > MAX_RECOVERABLE_NON_CONFORMING_SEC) {
                resolved = ConformanceStatus.CONTINGENT;
                String timeoutMsg = String.format(
                        "Unrecovered non-conformance lasted %ds (exceeded %ds limit)",
                        unrecoveredSec, MAX_RECOVERABLE_NON_CONFORMING_SEC);
                violations.add(timeoutMsg);
                if (markEmergencyReported(flightId, "conformance_timeout")) {
                    emergencyNotices.add(new EmergencyNotice(flight, "conformance_timeout", "critical",
                            timeoutMsg, effectiveTelemetry,
                            Map.of("nonConformingSeconds", unrecoveredSec)));
                }
            }
        } else if (!enforceRecoverableTimeout) {
            conformance.setNonConformingSince(null);
            conformance.setCurrentExcursionStartedAt(null);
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

    Integer getLastMatchedSegmentIndex(String flightId) {
        return flightId != null ? lastMatchedSegmentIndex.get(flightId) : null;
    }

    private CrossTrackResult calculateCrossTrackError(
            String flightId,
            double pLat,
            double pLon,
            double pAlt,
            List<List<Double>> coordinates,
            Double cruisingAltitude,
            double corridorRadiusM,
            double altitudeBufferM) {
        if (coordinates == null || coordinates.isEmpty()) {
            return new CrossTrackResult(0.0, 0.0, pAlt, -1, 0.0);
        }

        CompiledRoute compiled = getOrCompileRoute(flightId, coordinates, cruisingAltitude);
        if (compiled == null) {
            return new CrossTrackResult(0.0, 0.0, pAlt, -1, 0.0);
        }

        double px = (pLon - compiled.refLon()) * compiled.metersPerDegLon();
        double py = (pLat - compiled.refLat()) * METERS_PER_DEG_LAT;

        if (compiled.segments().length == 0) {
            double dx = px - compiled.ptX()[0];
            double dy = py - compiled.ptY()[0];
            double dist = Math.hypot(dx, dy);
            double wAlt = compiled.ptZ()[0];
            return new CrossTrackResult(dist, Math.abs(pAlt - wAlt), wAlt, 0, 0.0);
        }

        EnuSegment[] segments = compiled.segments();
        int numSegs = segments.length;

        double best3dError = Double.MAX_VALUE;
        double minDistance = Double.MAX_VALUE;
        double correspondingVerticalError = 0.0;
        double correspondingExpectedAlt = compiled.defaultAlt();
        int bestSegIdx = 0;
        double bestT = 0.0;

        Integer cursor = flightId != null ? lastMatchedSegmentIndex.get(flightId) : null;
        int winStart = -1;
        int winEnd = -1;
        if (cursor != null && cursor >= 0 && cursor < numSegs) {
            winStart = Math.max(0, cursor - 1);
            winEnd = Math.min(numSegs - 1, cursor + 3);
            for (int i = winStart; i <= winEnd; i++) {
                SegmentEval eval = evaluateEnuSegment(px, py, pAlt, segments[i], corridorRadiusM);
                if (eval.err3d() + 1e-6 < best3dError
                        || (Math.abs(eval.err3d() - best3dError) <= 1e-6 && eval.dist2d() < minDistance)) {
                    best3dError = eval.err3d();
                    minDistance = eval.dist2d();
                    correspondingVerticalError = eval.vertErr();
                    correspondingExpectedAlt = eval.expectedAlt();
                    bestSegIdx = i;
                    bestT = eval.t();
                }
            }
            if (minDistance <= corridorRadiusM && correspondingVerticalError <= altitudeBufferM) {
                if (flightId != null) {
                    lastMatchedSegmentIndex.put(flightId, bestSegIdx);
                }
                double remainingM = (1.0 - bestT) * segments[bestSegIdx].len2d()
                        + compiled.suffixDist()[bestSegIdx + 1];
                return new CrossTrackResult(minDistance, correspondingVerticalError, correspondingExpectedAlt,
                        bestSegIdx, remainingM);
            }
        }

        for (int i = 0; i < numSegs; i++) {
            if (i >= winStart && i <= winEnd) {
                continue;
            }
            EnuSegment seg = segments[i];
            double dxBox = px < seg.minX() ? (seg.minX() - px) : (px > seg.maxX() ? (px - seg.maxX()) : 0.0);
            double dyBox = py < seg.minY() ? (seg.minY() - py) : (py > seg.maxY() ? (py - seg.maxY()) : 0.0);
            if (best3dError < Double.MAX_VALUE && (dxBox * dxBox + dyBox * dyBox) > (best3dError * best3dError)) {
                continue;
            }
            SegmentEval eval = evaluateEnuSegment(px, py, pAlt, seg, corridorRadiusM);
            if (eval.err3d() + 1e-6 < best3dError
                    || (Math.abs(eval.err3d() - best3dError) <= 1e-6 && eval.dist2d() < minDistance)) {
                best3dError = eval.err3d();
                minDistance = eval.dist2d();
                correspondingVerticalError = eval.vertErr();
                correspondingExpectedAlt = eval.expectedAlt();
                bestSegIdx = i;
                bestT = eval.t();
            }
        }

        if (flightId != null) {
            lastMatchedSegmentIndex.put(flightId, bestSegIdx);
        }
        double remainingM = (1.0 - bestT) * segments[bestSegIdx].len2d() + compiled.suffixDist()[bestSegIdx + 1];
        return new CrossTrackResult(minDistance, correspondingVerticalError, correspondingExpectedAlt,
                bestSegIdx, remainingM);
    }

    private record SegmentEval(double dist2d, double vertErr, double expectedAlt, double err3d, double t) {
    }

    private static SegmentEval evaluateEnuSegment(
            double px,
            double py,
            double pAlt,
            EnuSegment seg,
            double corridorRadiusM) {
        double dist2d;
        double vertErr;
        double expectedAlt;
        double t;

        if (seg.verticalShaft()) {
            double d1 = Math.hypot(px - seg.x1(), py - seg.y1());
            double d2 = Math.hypot(px - seg.x2(), py - seg.y2());
            dist2d = Math.min(d1, d2);
            t = d2 < d1 ? 1.0 : 0.0;
            double minSegAlt = Math.min(seg.z1(), seg.z2());
            double maxSegAlt = Math.max(seg.z1(), seg.z2());
            vertErr = pAlt < minSegAlt ? (minSegAlt - pAlt) : (pAlt > maxSegAlt ? (pAlt - maxSegAlt) : 0.0);
            expectedAlt = Math.max(minSegAlt, Math.min(maxSegAlt, pAlt));
        } else {
            double rawT = ((px - seg.x1()) * seg.dx() + (py - seg.y1()) * seg.dy()) * seg.invLen2dSq();
            t = Math.max(0.0, Math.min(1.0, rawT));
            double projX = seg.x1() + t * seg.dx();
            double projY = seg.y1() + t * seg.dy();
            dist2d = Math.hypot(px - projX, py - projY);

            double nominalAlt = seg.z1() + t * seg.dz();
            double slopeMargin = Math.abs(seg.dz()) > 1e-3
                    ? Math.min(corridorRadiusM, 15.0) * (Math.abs(seg.dz()) / seg.len2d())
                    : 0.0;

            if (seg.terminalVtolRamp()) {
                double maxSegAlt = Math.max(seg.z1(), seg.z2());
                boolean inRampFootprint = (rawT >= 0.0 && rawT <= 1.0)
                        || (seg.dz() > 0.0 && rawT < 0.0 && dist2d <= 15.0)
                        || (seg.dz() < 0.0 && rawT > 1.0 && dist2d <= 15.0);
                if (inRampFootprint && pAlt >= nominalAlt - slopeMargin && pAlt <= maxSegAlt) {
                    vertErr = 0.0;
                    expectedAlt = pAlt;
                } else if (pAlt < nominalAlt - slopeMargin) {
                    vertErr = (nominalAlt - slopeMargin) - pAlt;
                    expectedAlt = nominalAlt;
                } else {
                    vertErr = Math.max(0.0, pAlt - maxSegAlt);
                    expectedAlt = maxSegAlt;
                }
            } else {
                expectedAlt = nominalAlt;
                vertErr = Math.max(0.0, Math.abs(pAlt - nominalAlt) - slopeMargin);
            }
        }

        return new SegmentEval(dist2d, vertErr, expectedAlt, Math.hypot(dist2d, vertErr), t);
    }

    private CompiledRoute getOrCompileRoute(
            String flightId,
            List<List<Double>> coordinates,
            Double cruisingAltitude) {
        double defaultAlt = cruisingAltitude != null ? cruisingAltitude : 50.0;
        RouteFingerprint fp = fingerprintRoute(coordinates, defaultAlt);
        if (flightId != null) {
            CompiledRoute cached = compiledRoutes.get(flightId);
            if (cached != null && cached.fingerprint().equals(fp)) {
                return cached;
            }
        }

        List<double[]> validPts = new ArrayList<>(coordinates.size());
        for (List<Double> c : coordinates) {
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                double z = (c.size() >= 3 && c.get(2) != null) ? c.get(2) : defaultAlt;
                validPts.add(new double[] { c.get(0), c.get(1), z });
            }
        }
        if (validPts.isEmpty()) {
            return null;
        }

        double refLon = validPts.getFirst()[0];
        double refLat = validPts.getFirst()[1];
        double metersPerDegLon = METERS_PER_DEG_LAT * Math.max(1e-6, Math.cos(Math.toRadians(refLat)));

        int n = validPts.size();
        double[] ptX = new double[n];
        double[] ptY = new double[n];
        double[] ptZ = new double[n];
        for (int i = 0; i < n; i++) {
            double[] p = validPts.get(i);
            ptX[i] = (p[0] - refLon) * metersPerDegLon;
            ptY[i] = (p[1] - refLat) * METERS_PER_DEG_LAT;
            ptZ[i] = p[2];
        }

        int numSegs = Math.max(0, n - 1);
        double[] segLen2d = new double[numSegs];
        boolean[] isVert = new boolean[numSegs];
        for (int i = 0; i < numSegs; i++) {
            double dx = ptX[i + 1] - ptX[i];
            double dy = ptY[i + 1] - ptY[i];
            double len2d = Math.hypot(dx, dy);
            segLen2d[i] = len2d;
            isVert[i] = len2d <= 2.0;
        }

        EnuSegment[] segments = new EnuSegment[numSegs];
        for (int i = 0; i < numSegs; i++) {
            double x1 = ptX[i];
            double y1 = ptY[i];
            double z1 = ptZ[i];
            double x2 = ptX[i + 1];
            double y2 = ptY[i + 1];
            double z2 = ptZ[i + 1];
            double dx = x2 - x1;
            double dy = y2 - y1;
            double dz = z2 - z1;
            double len2d = segLen2d[i];
            double len2dSq = dx * dx + dy * dy;
            double invLen2dSq = len2dSq > 1e-9 ? (1.0 / len2dSq) : 0.0;

            boolean depVtolRamp = !isVert[i] && dz > 1.0 && i > 0 && isVert[i - 1] && ptZ[i - 1] <= 1.0;
            boolean arrVtolRamp = !isVert[i] && dz < -1.0 && (i + 1) < numSegs && isVert[i + 1] && ptZ[i + 2] <= 1.0;

            segments[i] = new EnuSegment(
                    x1, y1, z1, x2, y2, z2, dx, dy, dz,
                    len2d, invLen2dSq,
                    Math.min(x1, x2), Math.max(x1, x2), Math.min(y1, y2), Math.max(y1, y2),
                    isVert[i],
                    depVtolRamp || arrVtolRamp);
        }

        double[] suffixDist = new double[n];
        for (int i = n - 2; i >= 0; i--) {
            suffixDist[i] = suffixDist[i + 1] + segLen2d[i];
        }

        CompiledRoute compiled = new CompiledRoute(
                fp, refLat, refLon, metersPerDegLon, defaultAlt, ptX, ptY, ptZ, segments, suffixDist);
        if (flightId != null) {
            compiledRoutes.put(flightId, compiled);
            lastMatchedSegmentIndex.remove(flightId);
        }
        return compiled;
    }

    private static RouteFingerprint fingerprintRoute(List<List<Double>> coordinates, double defaultAlt) {
        long h1 = 0x9E3779B97F4A7C15L;
        long h2 = 0xC2B2AE3D27D4EB4FL;
        for (List<Double> c : coordinates) {
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                long lonBits = Double.doubleToLongBits(c.get(0));
                long latBits = Double.doubleToLongBits(c.get(1));
                long altBits = (c.size() >= 3 && c.get(2) != null)
                        ? Double.doubleToLongBits(c.get(2))
                        : Double.doubleToLongBits(defaultAlt);
                h1 = (h1 * 31L) ^ lonBits ^ Long.rotateLeft(latBits, 21) ^ Long.rotateLeft(altBits, 43);
                h2 = (h2 * 131L) ^ altBits ^ Long.rotateLeft(lonBits, 17) ^ Long.rotateLeft(latBits, 37);
            }
        }
        return new RouteFingerprint(h1, h2, coordinates.size(), Double.doubleToLongBits(defaultAlt));
    }

    static Double estimateRemainingSeconds(CrossTrackResult result, Double groundSpeedMs) {
        if (result == null || groundSpeedMs == null || groundSpeedMs <= 0.5) {
            return null;
        }
        return result.remainingDistanceM() / groundSpeedMs;
    }

    record CrossTrackResult(
            double crossTrackDistanceM,
            double verticalErrorM,
            double expectedAltitudeM,
            int matchedSegmentIndex,
            double remainingDistanceM) {
        CrossTrackResult(double crossTrackDistanceM, double verticalErrorM, double expectedAltitudeM) {
            this(crossTrackDistanceM, verticalErrorM, expectedAltitudeM, -1, 0.0);
        }
    }

    private record ConflictNotice(Flight flight, FlightConformance conformance, TelemetryBriefVm telemetry,
            String message, String conflictType, String alertType) {
    }

    private record EmergencyNotice(Flight flight, String emergencyType, String severity, String message,
            TelemetryBriefVm telemetry, Map<String, Object> detectionData) {
    }

    private record ExternalLandingCompletion(
            String flightId,
            FlightStatus status,
            String departureHubId,
            String arrivalHubId,
            Double latitude,
            Double longitude,
            List<List<Double>> plannedCoords,
            List<List<Double>> contingencyCoords) {
    }

    private record EvaluationOutcome(Flight flight, FlightConformance conformance,
            List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices,
            Integer reachedWaypointIndex, boolean waitForConfirmation, boolean recoveredToConformant,
            ExternalLandingCompletion landingCompletion) {
        EvaluationOutcome(Flight flight, FlightConformance conformance,
                List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices,
                Integer reachedWaypointIndex) {
            this(flight, conformance, conflictNotices, emergencyNotices, reachedWaypointIndex, false, false, null);
        }
    }
}
