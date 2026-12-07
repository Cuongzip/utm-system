package com.utm.conflict.service;

import com.utm.conflict.config.ServiceUrlConfig;
import com.utm.conflict.mapper.ConflictDetectionMapper;
import com.utm.conflict.model.Conflict;
import com.utm.conflict.model.enumeration.ConflictSeverity;
import com.utm.conflict.model.enumeration.ConflictStatus;
import com.utm.conflict.model.enumeration.ConflictType;
import com.utm.conflict.model.enumeration.EncounterGeometry;
import com.utm.conflict.repository.ConflictRepository;
import com.utm.conflict.viewmodel.client.AirspaceCheckPostVm;
import com.utm.conflict.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.conflict.viewmodel.client.AlertTriggerPostVm;
import com.utm.conflict.viewmodel.client.EmergencyReportPostVm;
import com.utm.conflict.viewmodel.client.FlightBriefVm;
import com.utm.conflict.viewmodel.client.FlightListBriefVm;
import com.utm.conflict.viewmodel.client.GeoJsonLineStringVm;
import com.utm.conflict.viewmodel.client.TelemetryBriefVm;
import com.utm.conflict.viewmodel.conflict.ConflictScanResultVm;
import com.utm.conflict.viewmodel.conflict.StrategicTrajectoryCheckPostVm;
import com.utm.conflict.viewmodel.conflict.StrategicTrajectoryCheckResultVm;
import com.utm.conflict.viewmodel.conflict.StrategicTrajectoryPointVm;
import com.utm.conflict.viewmodel.conflict.TrajectoryConflictDetailVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

@Service
@Slf4j
public class ConflictDetectionServiceImpl implements ConflictDetectionService {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final int MAX_CACHED_TELEMETRY_FLIGHTS = 500;
    private static final long TELEMETRY_CACHE_TTL_SECONDS = 30L;
    private static final long ACTIVE_FLIGHTS_CACHE_TTL_MS = 3_000L;
    private static final long ACTIVE_FLIGHTS_STALE_MAX_MS = 30_000L;
    private static final double AIRSPACE_CACHE_MAX_HORIZ_DELTA_M = 15.0;
    private static final double AIRSPACE_CACHE_MAX_VERT_DELTA_M = 3.0;
    private static final long AIRSPACE_CACHE_TTL_MS = 2_000L;
    private static final int MAX_AIRSPACE_CACHE_ENTRIES = 1_000;
    private static final long SNAPSHOT_MIN_INTERVAL_MS = 2_000L;
    private static final long SNAPSHOT_CACHE_TTL_MS = 300_000L;
    private static final int MAX_SNAPSHOT_CACHE_ENTRIES = 2_000;
    private static final double METERS_PER_DEGREE_CONSERVATIVE = 110_574.0;
    private static final double MAX_SUM_HORIZ_PADDING_M = 60.0;
    private static final double SHORT_RANGE_ENU_MAX_M = 50_000.0;
    private static final long MIN_PERSISTENCE_EPOCH_STEP_MS = 500L;
    private static final double ACAS_NON_CROSSING_TCPA_SEC = 12.0;
    private static final Set<String> TERMINAL_FLIGHT_STATUSES = Set.of(
            "completed", "cancelled", "aborted", "rejected", "emergency_landing");
    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED,
            ConflictStatus.NOTIFIED,
            ConflictStatus.ACKNOWLEDGED,
            ConflictStatus.RESOLVING);

    private final ConflictRepository conflictRepository;
    private final ConflictSnapshotService conflictSnapshotService;
    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final ConflictDetectionMapper conflictDetectionMapper;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, CachedTelemetry> latestTelemetryCache = new ConcurrentHashMap<>();
    private final Map<Long, Set<String>> telemetrySpatialGrid = new ConcurrentHashMap<>();
    private final Map<String, Long> flightSpatialCell = new ConcurrentHashMap<>();
    private final Map<String, Instant> pairResolutionCooldownUntil = new ConcurrentHashMap<>();
    private final Map<String, PairPersistenceState> pairPersistenceWindows = new ConcurrentHashMap<>();
    private final Map<String, Instant> pairLastConflictAt = new ConcurrentHashMap<>();
    private final AtomicReference<CachedActiveFlights> activeFlightsCache = new AtomicReference<>();
    private final ReentrantLock activeFlightsRefreshLock = new ReentrantLock();
    private final Set<String> flightsWithOpenAirspaceBreach = ConcurrentHashMap.newKeySet();
    private final Set<String> flightsWithActivePairConflicts = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean pairConflictCacheInitialized = new AtomicBoolean(false);
    private final Map<String, CachedAirspaceCheck> airspaceCheckCache = new ConcurrentHashMap<>();
    private final Map<String, SnapshotThrottleState> lastSnapshotByConflict = new ConcurrentHashMap<>();

    private record PersistenceSample(Instant sampleEpoch, Instant recordedAt, boolean hit) {
    }

    private static final class PairPersistenceState {
        final Deque<PersistenceSample> samples = new ArrayDeque<>();
        Instant lastSampleTsA;
        Instant lastSampleTsB;
        String lastTriggerFlightId;
        Instant lastSampleEpoch;
        Instant lastWallUpdatedAt;
    }

    @Value("${utm.conflict.threshold.horizontal-m:150.0}")
    private double horizontalThresholdM = 150.0;

    @Value("${utm.conflict.threshold.vertical-m:30.0}")
    private double verticalThresholdM = 30.0;

    @Value("${utm.conflict.threshold.critical-horizontal-m:50.0}")
    private double criticalHorizontalM = 50.0;

    @Value("${utm.conflict.threshold.critical-vertical-m:15.0}")
    private double criticalVerticalM = 15.0;

    @Value("${utm.conflict.threshold.predicted-tcpa-sec:90.0}")
    private double predictedTcpaMaxSec = 90.0;

    @Value("${utm.conflict.threshold.predicted-distance-m:1000.0}")
    private double predictedMaxDistanceM = 1000.0;

    @Value("${utm.conflict.threshold.acas-ra-tcpa-sec:18.0}")
    private double acasRaTcpaSec = 18.0;

    @Value("${utm.conflict.threshold.acas-ra-distance-m:500.0}")
    private double acasRaMaxDistanceM = 500.0;

    @Value("${utm.conflict.daa.sum-horiz-z-score:1.5}")
    private double sumHorizZScore = 1.5;

    @Value("${utm.conflict.daa.sum-vert-z-score:0.75}")
    private double sumVertZScore = 0.75;

    @Value("${utm.conflict.daa.persistence-m:2}")
    private int daaPersistenceM = 2;

    @Value("${utm.conflict.daa.persistence-n:4}")
    private int daaPersistenceN = 4;

    @Value("${utm.conflict.daa.persistence-time-sec:4.0}")
    private double daaPersistenceTimeSec = 4.0;

    @Value("${utm.conflict.daa.hysteresis-time-sec:5.0}")
    private double daaHysteresisTimeSec = 5.0;

    @Autowired
    public ConflictDetectionServiceImpl(
            ConflictRepository conflictRepository,
            ConflictSnapshotService conflictSnapshotService,
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            ConflictDetectionMapper conflictDetectionMapper,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.conflictRepository = conflictRepository;
        this.conflictSnapshotService = conflictSnapshotService;
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.conflictDetectionMapper = conflictDetectionMapper;
        this.transactionTemplate = transactionTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    void hydrateActiveConflictSets() {
        try {
            List<Conflict> openConflicts = conflictRepository.findByStatusInOrderByDetectedAtDesc(ACTIVE_STATUSES);
            if (openConflicts != null) {
                for (Conflict c : openConflicts) {
                    if (c.getSecondaryFlightId() == null && c.getConflictType() == ConflictType.AIRSPACE_BREACH && c.getPrimaryFlightId() != null) {
                        flightsWithOpenAirspaceBreach.add(c.getPrimaryFlightId());
                    } else if (c.getPrimaryFlightId() != null && c.getSecondaryFlightId() != null) {
                        flightsWithActivePairConflicts.add(c.getPrimaryFlightId());
                        flightsWithActivePairConflicts.add(c.getSecondaryFlightId());
                    }
                }
            }
            pairConflictCacheInitialized.set(true);
        } catch (Exception ex) {
            log.warn("Could not hydrate active conflict flight sets: {}", ex.getMessage());
        }
    }

    @Override
    public void trackActiveConflict(String primaryFlightId, String secondaryFlightId, boolean airspaceBreach) {
        if (airspaceBreach && primaryFlightId != null && !primaryFlightId.isBlank()) {
            flightsWithOpenAirspaceBreach.add(primaryFlightId.trim());
        } else if (primaryFlightId != null && !primaryFlightId.isBlank() && secondaryFlightId != null && !secondaryFlightId.isBlank()) {
            flightsWithActivePairConflicts.add(primaryFlightId.trim());
            flightsWithActivePairConflicts.add(secondaryFlightId.trim());
        }
    }

    @Scheduled(fixedDelay = 60_000L)
    void scheduledCacheMaintenance() {
        if (!pairConflictCacheInitialized.get()) {
            hydrateActiveConflictSets();
        }
        CachedActiveFlights cached = activeFlightsCache.get();
        Set<String> activeIds = (cached != null && cached.activeFlightsById() != null)
                ? cached.activeFlightsById().keySet()
                : Collections.emptySet();
        pruneStalePairMaps(activeIds);
    }

    @Override
    public void evaluateLiveTelemetry(TelemetryBriefVm incomingTelemetry) {
        if (incomingTelemetry == null || incomingTelemetry.latitude() == null
                || incomingTelemetry.longitude() == null || incomingTelemetry.effectiveAltitudeM() == null
                || incomingTelemetry.flightId() == null) {
            return;
        }
        double incomingEffAlt = incomingTelemetry.effectiveAltitudeM();

        cacheLatestTelemetry(incomingTelemetry.flightId(), incomingTelemetry);

        CachedActiveFlights activeSnapshot = fetchActiveFlightsCachedSnapshot();
        List<FlightBriefVm> activeFlights = activeSnapshot.flights();
        Map<String, FlightBriefVm> activeFlightsById = activeSnapshot.activeFlightsById();
        FlightBriefVm currentFlight = activeFlightsById.get(incomingTelemetry.flightId());

        AirspaceCheckResponseVm airspaceCheck = checkAirspaceCompliance(incomingTelemetry);
        EffectiveAirspaceBreach breach = extractEffectiveAirspaceViolation(
                airspaceCheck, currentFlight, incomingTelemetry, incomingTelemetry.flightId());
        if (breach != null) {
            String breachedZoneId = breach.zoneId();
            String createdConflictId = runInTransactionResult(() -> {
                List<Conflict> existingAirspaceConflicts = conflictRepository
                        .findByPrimaryFlightIdAndStatusIn(incomingTelemetry.flightId(), ACTIVE_STATUSES)
                        .stream()
                        .filter(c -> c.getSecondaryFlightId() == null)
                        .filter(c -> c.getConflictType() == ConflictType.AIRSPACE_BREACH)
                        .filter(c -> breachedZoneId == null || c.getAirspaceZoneId() == null
                                || breachedZoneId.equals(c.getAirspaceZoneId()))
                        .toList();

                if (existingAirspaceConflicts.isEmpty()) {
                    Conflict singleConflict = conflictDetectionMapper.toLiveSingleFlightConflict(
                            incomingTelemetry.flightId(),
                            ConflictType.AIRSPACE_BREACH,
                            breach.severity(),
                            incomingTelemetry.latitude(),
                            incomingTelemetry.longitude(),
                            incomingEffAlt,
                            breach.description());
                    singleConflict.setAirspaceZoneId(breach.zoneUuidOrNull());
                    singleConflict.setEncounterGeometry(EncounterGeometry.AIRSPACE_OR_SINGLE);
                    singleConflict.setPrimaryFlightId(incomingTelemetry.flightId());
                    singleConflict.setGiveWayFlightId(incomingTelemetry.flightId());
                    singleConflict.setRightOfWayRule("AIRSPACE_COMPLIANCE");
                    attachMessageMetadata(singleConflict, breach.messageKey(), breach.messageParams());
                    singleConflict = conflictRepository.save(singleConflict);

                    conflictSnapshotService.recordSnapshot(
                            singleConflict,
                            incomingTelemetry.latitude(), incomingTelemetry.longitude(), incomingEffAlt,
                            null, null, null,
                            0.0, 0.0, 0, breach.severity());
                    return singleConflict.getId();
                }
                return null;
            });
            flightsWithOpenAirspaceBreach.add(incomingTelemetry.flightId());

            if (createdConflictId != null) {
                triggerAlert(
                        incomingTelemetry.droneId(),
                        incomingTelemetry.flightId(),
                        createdConflictId,
                        "AIRSPACE_BREACH",
                        toAlertSeverity(breach.severity()),
                        breach.alertMessage(),
                        incomingEffAlt,
                        breach.thresholdAltitude() != null ? breach.thresholdAltitude() : 120.0,
                        breach.alertMessageKey(),
                        breach.alertMessageParams());
                log.warn("LIVE CONFLICT DETECTED: Airspace breach for flight {} ({})",
                        incomingTelemetry.flightId(), breach.description());
            }
        } else if (airspaceCheck != null && flightsWithOpenAirspaceBreach.contains(incomingTelemetry.flightId())) {
            List<String> resolvedIds = runInTransactionResult(() -> {
                List<Conflict> openBreaches = conflictRepository
                        .findByPrimaryFlightIdAndStatusIn(incomingTelemetry.flightId(), ACTIVE_STATUSES)
                        .stream()
                        .filter(c -> c.getSecondaryFlightId() == null
                                && c.getConflictType() == ConflictType.AIRSPACE_BREACH)
                        .toList();
                List<String> ids = new ArrayList<>();
                for (Conflict open : openBreaches) {
                    conflictDetectionMapper.resolveConflictAuto(open, "SYSTEM_AUTO");
                    conflictRepository.save(open);
                    ids.add(open.getId());
                }
                return ids;
            });
            flightsWithOpenAirspaceBreach.remove(incomingTelemetry.flightId());
            if (resolvedIds != null) {
                for (String resolvedId : resolvedIds) {
                    autoResolveLinkedAlerts(resolvedId, "Flight exited restricted or non-compliant airspace band");
                    log.info("LIVE AIRSPACE BREACH AUTO-RESOLVED: Conflict {} cleared airspace band", resolvedId);
                }
            }
        }

        Set<String> activePartnerFlightIds = Collections.emptySet();
        Set<String> nonAcasPartnerFlightIds = Collections.emptySet();
        if (activeFlights.size() > 1
                && (!pairConflictCacheInitialized.get()
                        || flightsWithActivePairConflicts.contains(incomingTelemetry.flightId()))) {
            List<Conflict> activePairsForFlight = conflictRepository.findActivePairConflictsForFlight(
                    incomingTelemetry.flightId(), ACTIVE_STATUSES);
            if (activePairsForFlight != null && !activePairsForFlight.isEmpty()) {
                flightsWithActivePairConflicts.add(incomingTelemetry.flightId());
                activePartnerFlightIds = new HashSet<>();
                nonAcasPartnerFlightIds = new HashSet<>();
                for (Conflict c : activePairsForFlight) {
                    String partnerId = null;
                    if (incomingTelemetry.flightId().equals(c.getPrimaryFlightId())
                            && c.getSecondaryFlightId() != null) {
                        partnerId = c.getSecondaryFlightId();
                    } else if (incomingTelemetry.flightId().equals(c.getSecondaryFlightId())
                            && c.getPrimaryFlightId() != null) {
                        partnerId = c.getPrimaryFlightId();
                    }
                    if (partnerId != null) {
                        activePartnerFlightIds.add(partnerId);
                        flightsWithActivePairConflicts.add(partnerId);
                        if (!isAlreadyAcasResolving(c)) {
                            nonAcasPartnerFlightIds.add(partnerId);
                        }
                    }
                }
            } else {
                flightsWithActivePairConflicts.remove(incomingTelemetry.flightId());
            }
        }

        boolean incomingGroundOrPad = isGroundOrTerminalPadPhase(incomingTelemetry);
        Set<String> candidateFlightIds = collectSpatialCandidates(
                incomingTelemetry.latitude(),
                incomingTelemetry.longitude(),
                incomingTelemetry.flightId(),
                activePartnerFlightIds,
                activeFlights);
        for (String otherFlightId : candidateFlightIds) {
            FlightBriefVm otherFlight = activeFlightsById.get(otherFlightId);
            if (otherFlight == null || otherFlight.id().equals(incomingTelemetry.flightId())) {
                continue;
            }
            if (incomingGroundOrPad && !activePartnerFlightIds.contains(otherFlight.id())) {
                continue;
            }
            TelemetryBriefVm otherTelemetry = getCachedOrFetchLatestTelemetry(otherFlight.id());
            if (otherTelemetry == null || otherTelemetry.latitude() == null
                    || otherTelemetry.longitude() == null || otherTelemetry.effectiveAltitudeM() == null) {
                continue;
            }
            double otherEffAlt = otherTelemetry.effectiveAltitudeM();
            if (incomingGroundOrPad || isGroundOrTerminalPadPhase(otherTelemetry)) {
                if (activePartnerFlightIds.contains(otherFlight.id())) {
                    autoResolvePairConflictsLive(
                            incomingTelemetry.flightId(),
                            otherFlight.id(),
                            activeFlights,
                            "Flight entered ground or terminal pad phase",
                            true);
                }
                continue;
            }

            double distVert = Math.abs(incomingEffAlt - otherEffAlt);
            double sumHorizPaddingM = computeSumHorizontalPadding(incomingTelemetry, otherTelemetry);
            double sumVertPaddingM = computeSumVerticalPadding(incomingTelemetry, otherTelemetry);
            double effHorizThresholdM = horizontalThresholdM + sumHorizPaddingM;
            double effVertThresholdM = verticalThresholdM + sumVertPaddingM;
            CpaResult cpa = calculateCpa(incomingTelemetry, otherTelemetry, effHorizThresholdM, effVertThresholdM);
            double distHoriz = cpa.currentDistance();
            String pairKey = canonicalPairKey(incomingTelemetry.flightId(), otherFlight.id());

            boolean isSeparationLoss = (distHoriz < effHorizThresholdM) && (distVert < effVertThresholdM);
            boolean isPredictedLoss = cpa.wellClearBreachPredicted()
                    && (cpa.wellClearEntrySec() > 0.0 || cpa.tcpa() > 0.0)
                    && (distHoriz < predictedMaxDistanceM);
            boolean immediateNmac = isImmediateNmac(distHoriz, distVert);
            boolean imminentAcasRa = isImminentAcasRa(distHoriz, distVert, cpa);

            if (isSeparationLoss || isPredictedLoss) {
                pairLastConflictAt.put(pairKey, Instant.now());
                int persistenceHits = recordPersistenceSample(
                        pairKey,
                        incomingTelemetry.flightId(), incomingTelemetry,
                        otherFlight.id(), otherTelemetry,
                        incomingTelemetry.flightId(),
                        true);
                ConflictSeverity severity = determinePairSeverity(distHoriz, distVert, isPredictedLoss, cpa);
                FlightBriefVm primaryBrief = currentFlight != null
                        ? currentFlight
                        : new FlightBriefVm(incomingTelemetry.flightId(), incomingTelemetry.flightId(), primaryDroneIdFallback(incomingTelemetry), null);
                SeraRightOfWayEvaluator.Decision sera = SeraRightOfWayEvaluator.evaluate(
                        SeraRightOfWayEvaluator.participant(primaryBrief, incomingTelemetry, false),
                        SeraRightOfWayEvaluator.participant(otherFlight, otherTelemetry, false));
                ConflictType conflictType = sera.encounterGeometry() != EncounterGeometry.UNKNOWN
                        ? SeraRightOfWayEvaluator.toConflictType(sera.encounterGeometry())
                        : determineConflictType(incomingTelemetry.heading(), otherTelemetry.heading());
                double midLat = (incomingTelemetry.latitude() + otherTelemetry.latitude()) / 2.0;
                double midLon = (incomingTelemetry.longitude() + otherTelemetry.longitude()) / 2.0;
                double midAlt = (incomingEffAlt + otherEffAlt) / 2.0;
                int timeToConflict = Math.max(0, (int) Math.round(cpa.tcpa()));
                String primaryLabel = currentFlight != null && currentFlight.flightNumber() != null
                        && !currentFlight.flightNumber().isBlank()
                                ? currentFlight.flightNumber()
                                : incomingTelemetry.flightId();
                String secondaryLabel = otherFlight.flightNumber() != null && !otherFlight.flightNumber().isBlank()
                        ? otherFlight.flightNumber()
                        : otherFlight.id();
                String primaryDroneId = incomingTelemetry.droneId() != null && !incomingTelemetry.droneId().isBlank()
                        ? incomingTelemetry.droneId()
                        : (currentFlight != null ? currentFlight.droneId() : null);
                String secondaryDroneId = otherFlight.droneId() != null && !otherFlight.droneId().isBlank()
                        ? otherFlight.droneId()
                        : otherTelemetry.droneId();
                AcasVerticalPlan acasPlan = imminentAcasRa
                        ? computeCoordinatedVerticalPlan(
                                incomingTelemetry.flightId(), primaryLabel, primaryDroneId, incomingEffAlt,
                                otherFlight.id(), secondaryLabel, secondaryDroneId, otherEffAlt, sera, cpa)
                        : null;

                PairEvaluationOutcome outcome = runInTransactionResult(() -> {
                    List<Conflict> activeConflicts = conflictRepository.findActiveBetweenFlights(
                            incomingTelemetry.flightId(), otherFlight.id(), ACTIVE_STATUSES);

                    if (!activeConflicts.isEmpty()) {
                        String primaryConflictId = activeConflicts.getFirst().getId();
                        boolean alertEscalated = false;
                        boolean nmacEscalated = false;
                        boolean acasTriggered = false;
                        for (Conflict existing : activeConflicts) {
                            ConflictSeverity prevPeak = existing.getMaxSeverity() != null
                                    ? existing.getMaxSeverity()
                                    : existing.getSeverity();
                            boolean hadPreviousNmac = isNmacAlreadyDelegated(existing);
                            boolean crossedHigh = isAlertableSeverity(severity)
                                    && (prevPeak == null || !isAlertableSeverity(prevPeak));
                            boolean crossedCritical = isCriticalOrEmergency(severity)
                                    && (prevPeak == null || !isCriticalOrEmergency(prevPeak));
                            if (crossedHigh || crossedCritical) {
                                alertEscalated = true;
                            }
                            if (immediateNmac && !hadPreviousNmac) {
                                nmacEscalated = true;
                                markNmacDelegated(existing);
                            }
                            conflictDetectionMapper.updateSeparation(
                                    existing, midLat, midLon, midAlt, distHoriz, distVert, timeToConflict, severity);
                            applySeraAndDaaMetadata(existing, sera, sumHorizPaddingM, sumVertPaddingM, persistenceHits);
                            if (acasPlan != null && !isAlreadyAcasResolving(existing)) {
                                conflictDetectionMapper.markAcasResolving(existing, acasPlan.actions());
                                acasTriggered = true;
                            }
                            conflictRepository.save(existing);
                            recordOrderedSnapshot(
                                    existing,
                                    incomingTelemetry.flightId(), incomingTelemetry,
                                    otherFlight.id(), otherTelemetry,
                                    distHoriz, distVert, timeToConflict, severity, false);
                        }
                        return new PairEvaluationOutcome(
                                primaryConflictId, false, alertEscalated, nmacEscalated, acasTriggered);
                    }

                    if (!immediateNmac && isInResolutionGraceWindow(incomingTelemetry.flightId(), otherFlight.id())) {
                        return null;
                    }
                    if (!isPersistenceQualifiedForCreation(pairKey, persistenceHits, isSeparationLoss,
                            immediateNmac, imminentAcasRa, cpa)) {
                        return null;
                    }

                    Conflict newConflict = conflictDetectionMapper.toLiveEntity(
                            incomingTelemetry.flightId(),
                            otherFlight,
                            conflictType,
                            severity,
                            otherFlight.departureHubId(),
                            midLat,
                            midLon,
                            midAlt,
                            distHoriz,
                            distVert,
                            timeToConflict);
                    applySeraAndDaaMetadata(newConflict, sera, sumHorizPaddingM, sumVertPaddingM, persistenceHits);
                    if (newConflict != null && currentFlight != null && currentFlight.flightNumber() != null
                            && newConflict.getDescription() != null) {
                        newConflict.setDescription(newConflict.getDescription()
                                .replace(incomingTelemetry.flightId(), currentFlight.flightNumber()));
                    }
                    attachPairConflictMessageMetadata(
                            newConflict, primaryLabel, secondaryLabel, distHoriz, distVert, timeToConflict);
                    boolean acasTriggered = false;
                    if (newConflict != null && acasPlan != null) {
                        conflictDetectionMapper.markAcasResolving(newConflict, acasPlan.actions());
                        acasTriggered = true;
                    }
                    if (newConflict != null && immediateNmac) {
                        markNmacDelegated(newConflict);
                    }
                    newConflict = conflictRepository.save(newConflict);
                    recordOrderedSnapshot(
                            newConflict,
                            incomingTelemetry.flightId(), incomingTelemetry,
                            otherFlight.id(), otherTelemetry,
                            distHoriz, distVert, timeToConflict, severity, true);
                    return new PairEvaluationOutcome(
                            newConflict != null ? newConflict.getId() : null,
                            true,
                            isAlertableSeverity(severity),
                            immediateNmac,
                            acasTriggered);
                });

                if (outcome != null && outcome.conflictId() != null) {
                    flightsWithActivePairConflicts.add(incomingTelemetry.flightId());
                    flightsWithActivePairConflicts.add(otherFlight.id());
                    if (outcome.shouldExecuteAcas() && acasPlan != null) {
                        dispatchAcasAvoidanceCommands(outcome.conflictId(), acasPlan);
                    }
                    if (outcome.shouldAlert()) {
                        String alertMsg = buildPairAlertMessage(isSeparationLoss, secondaryLabel, distHoriz, cpa);
                        double breachVal = isSeparationLoss ? distHoriz : cpa.dcpa();
                        String alertMsgKey = isSeparationLoss
                                ? "ALERT_LOSS_OF_SEPARATION"
                                : "ALERT_PREDICTED_SEPARATION_LOSS";
                        Map<String, Object> alertMsgParams = buildPairAlertParams(
                                isSeparationLoss, secondaryLabel, distHoriz, cpa);
                        triggerAlert(
                                primaryDroneId,
                                incomingTelemetry.flightId(),
                                outcome.conflictId(),
                                "CONFLICT_PROXIMITY",
                                toAlertSeverity(severity),
                                alertMsg,
                                breachVal,
                                horizontalThresholdM,
                                alertMsgKey,
                                alertMsgParams);
                    }
                    if (outcome.shouldTriggerEmergency()) {
                        triggerPairNmacAudit(
                                primaryDroneId, incomingTelemetry.flightId(), primaryLabel,
                                secondaryDroneId, otherFlight.id(), secondaryLabel,
                                outcome.conflictId(), acasPlan,
                                incomingTelemetry.latitude(), incomingTelemetry.longitude(), incomingEffAlt,
                                otherTelemetry.latitude(), otherTelemetry.longitude(), otherEffAlt,
                                distHoriz, distVert);
                    }
                    if (outcome.newlyCreated()) {
                        log.warn("LIVE CONFLICT DETECTED: [{} - {}] Between Flight {} and Flight {} - Dist: {}m, Vert: {}m",
                                conflictType.getValue(), severity.getValue(),
                                primaryLabel, secondaryLabel,
                                Math.round(distHoriz), Math.round(distVert));
                    } else if (outcome.shouldAlert() || outcome.shouldTriggerEmergency() || outcome.shouldExecuteAcas()) {
                        log.warn("LIVE CONFLICT ESCALATED: [{} - {}] Conflict {} Between Flight {} and Flight {} - Dist: {}m, Vert: {}m",
                                conflictType.getValue(), severity.getValue(),
                                outcome.conflictId(), primaryLabel, secondaryLabel,
                                Math.round(distHoriz), Math.round(distVert));
                    }
                }
            } else {
                recordPersistenceSample(
                        pairKey,
                        incomingTelemetry.flightId(), incomingTelemetry,
                        otherFlight.id(), otherTelemetry,
                        incomingTelemetry.flightId(),
                        false);
                if (activePartnerFlightIds.contains(otherFlight.id())) {
                    boolean horizontallyClear = isHorizontallyClearOfConflict(distHoriz, cpa, sumHorizPaddingM);
                    boolean verticallyClear = isVerticallyClearOfConflict(distVert, cpa, sumVertPaddingM);
                    if (horizontallyClear
                            || (verticallyClear && nonAcasPartnerFlightIds.contains(otherFlight.id()))) {
                        autoResolvePairConflictsLive(
                                incomingTelemetry.flightId(),
                                otherFlight.id(),
                                activeFlights,
                                "Flights cleared safe separation buffer",
                                horizontallyClear);
                    }
                }
            }
        }
    }

    @Override
    public ConflictScanResultVm runConflictScan() {
        List<FlightBriefVm> activeFlights = fetchActiveFlights();
        if (activeFlights.isEmpty()) {
            latestTelemetryCache.clear();
            clearSpatialGrid();
            return conflictDetectionMapper.toScanResultVm(0, 0, 0, 0, 0, ZonedDateTime.now());
        }

        Set<String> activeFlightIds = new HashSet<>();
        Map<String, TelemetryBriefVm> activeTelemetryByFlight = fetchActiveTelemetryByFlight();
        List<FlightWithTelemetry> flightDataList = new ArrayList<>();
        for (FlightBriefVm flight : activeFlights) {
            activeFlightIds.add(flight.id());
            TelemetryBriefVm telemetry = activeTelemetryByFlight.get(flight.id());
            if (telemetry == null) {
                telemetry = fetchLatestTelemetry(flight.id());
            }
            if (telemetry != null && telemetry.latitude() != null && telemetry.longitude() != null
                    && telemetry.effectiveAltitudeM() != null) {
                cacheLatestTelemetry(flight.id(), telemetry);
                flightDataList.add(new FlightWithTelemetry(flight, telemetry));
            }
        }
        retainActiveTelemetryEntries(activeFlightIds);
        pruneStalePairMaps(activeFlightIds);

        List<Conflict> openAllActive = conflictRepository.findByStatusInOrderByDetectedAtDesc(ACTIVE_STATUSES);
        Map<String, List<Conflict>> openAirspaceByFlight = new LinkedHashMap<>();
        Map<String, List<Conflict>> openPairByKey = new LinkedHashMap<>();
        if (openAllActive != null) {
            for (Conflict activeConflict : openAllActive) {
                if (activeConflict.getSecondaryFlightId() == null
                        && activeConflict.getConflictType() == ConflictType.AIRSPACE_BREACH
                        && activeConflict.getPrimaryFlightId() != null) {
                    openAirspaceByFlight
                            .computeIfAbsent(activeConflict.getPrimaryFlightId(), k -> new ArrayList<>())
                            .add(activeConflict);
                    flightsWithOpenAirspaceBreach.add(activeConflict.getPrimaryFlightId());
                } else if (activeConflict.getPrimaryFlightId() != null
                        && activeConflict.getSecondaryFlightId() != null) {
                    openPairByKey
                            .computeIfAbsent(
                                    canonicalPairKey(
                                            activeConflict.getPrimaryFlightId(),
                                            activeConflict.getSecondaryFlightId()),
                                    k -> new ArrayList<>())
                            .add(activeConflict);
                    flightsWithActivePairConflicts.add(activeConflict.getPrimaryFlightId());
                    flightsWithActivePairConflicts.add(activeConflict.getSecondaryFlightId());
                }
            }
        }
        pairConflictCacheInitialized.set(true);

        int evaluatedPairs = 0;
        int newConflictsDetected = 0;
        int existingConflictsUpdated = 0;
        int resolvedConflictsCount = 0;
        Set<Conflict> handledOpenConflicts = Collections.newSetFromMap(new IdentityHashMap<>());

        List<AirspaceCheckResponseVm> airspaceChecks = checkAirspaceComplianceBatch(flightDataList);
        for (int ftIdx = 0; ftIdx < flightDataList.size(); ftIdx++) {
            FlightWithTelemetry ft = flightDataList.get(ftIdx);
            AirspaceCheckResponseVm airspaceCheck = airspaceChecks.get(ftIdx);
            EffectiveAirspaceBreach breach = extractEffectiveAirspaceViolation(
                    airspaceCheck, ft.flight(), ft.telemetry(), ft.flight().flightNumber());
            List<Conflict> openAirspaceForFlight = openAirspaceByFlight.getOrDefault(
                    ft.flight().id(), Collections.emptyList());
            if (breach != null) {
                String breachedZoneId = breach.zoneId();
                List<Conflict> existingSingleConflicts = openAirspaceForFlight
                        .stream()
                        .filter(c -> breachedZoneId == null || c.getAirspaceZoneId() == null
                                || breachedZoneId.equals(c.getAirspaceZoneId()))
                        .toList();

                if (existingSingleConflicts.isEmpty()) {
                    Conflict savedSingle = runInTransactionResult(() -> {
                        Conflict singleConflict = conflictDetectionMapper.toSingleFlightConflict(
                                ft.flight(),
                                ConflictType.AIRSPACE_BREACH,
                                breach.severity(),
                                ft.telemetry().latitude(),
                                ft.telemetry().longitude(),
                                ft.telemetry().altitude(),
                                breach.description());
                        singleConflict.setAirspaceZoneId(breach.zoneUuidOrNull());
                        singleConflict.setEncounterGeometry(EncounterGeometry.AIRSPACE_OR_SINGLE);
                        singleConflict.setGiveWayFlightId(ft.flight().id());
                        singleConflict.setRightOfWayRule("AIRSPACE_COMPLIANCE");
                        attachMessageMetadata(singleConflict, breach.messageKey(), breach.messageParams());
                        singleConflict = conflictRepository.save(singleConflict);

                        conflictSnapshotService.recordSnapshot(
                                singleConflict,
                                ft.telemetry().latitude(), ft.telemetry().longitude(), ft.telemetry().altitude(),
                                null, null, null,
                                0.0, 0.0, 0, breach.severity());
                        return singleConflict;
                    });
                    if (savedSingle != null) {
                        openAirspaceByFlight
                                .computeIfAbsent(ft.flight().id(), k -> new ArrayList<>())
                                .add(savedSingle);
                        flightsWithOpenAirspaceBreach.add(ft.flight().id());
                    }
                    newConflictsDetected++;

                    if (savedSingle != null) {
                        triggerAlert(
                                ft.flight().droneId(),
                                ft.flight().id(),
                                savedSingle.getId(),
                                "AIRSPACE_BREACH",
                                toAlertSeverity(breach.severity()),
                                breach.alertMessage(),
                                ft.telemetry().altitude(),
                                breach.thresholdAltitude() != null ? breach.thresholdAltitude() : 120.0,
                                breach.alertMessageKey(),
                                breach.alertMessageParams());
                    }
                    log.warn("SINGLE-FLIGHT CONFLICT DETECTED: Flight {} ({}) breached airspace zone: {}",
                            ft.flight().flightNumber(), ft.flight().id(), breach.description());
                }
            } else if (airspaceCheck != null) {
                if (!openAirspaceForFlight.isEmpty()) {
                    runInTransactionResult(() -> {
                        for (Conflict open : openAirspaceForFlight) {
                            conflictDetectionMapper.resolveConflictAuto(open, "SYSTEM_AUTO");
                            conflictRepository.save(open);
                        }
                        return null;
                    });
                    for (Conflict open : openAirspaceForFlight) {
                        handledOpenConflicts.add(open);
                        resolvedConflictsCount++;
                        autoResolveLinkedAlerts(open.getId(), "Flight exited restricted or non-compliant airspace band");
                    }
                }
                openAirspaceByFlight.remove(ft.flight().id());
                flightsWithOpenAirspaceBreach.remove(ft.flight().id());
            }
        }

        if (openAllActive != null) {
            for (Conflict open : openAllActive) {
                if (handledOpenConflicts.contains(open)) {
                    continue;
                }
                if (open.getSecondaryFlightId() == null
                        && open.getConflictType() == ConflictType.AIRSPACE_BREACH
                        && open.getPrimaryFlightId() != null
                        && !activeFlightIds.contains(open.getPrimaryFlightId())) {
                    runInTransactionResult(() -> {
                        conflictDetectionMapper.resolveConflictAuto(open, "SYSTEM_AUTO");
                        conflictRepository.save(open);
                        return null;
                    });
                    resolvedConflictsCount++;
                    autoResolveLinkedAlerts(open.getId(), "Flight completed or left active airspace");
                } else if (open.getSecondaryFlightId() != null
                        && (!activeFlightIds.contains(open.getPrimaryFlightId())
                                || !activeFlightIds.contains(open.getSecondaryFlightId()))) {
                    ResolvedConflictContext ctx = runInTransactionResult(() -> {
                        ResolvedConflictContext resolved = toResolvedContext(open);
                        conflictDetectionMapper.resolveConflictAuto(open, "SYSTEM_AUTO");
                        conflictRepository.save(open);
                        return resolved;
                    });
                    resolvedConflictsCount++;
                    if (open.getId() != null) lastSnapshotByConflict.remove(open.getId());
                    handlePostClearOfConflict(ctx, activeFlights, "Conflicting flight completed or exited airspace");
                }
            }
        }
        flightsWithOpenAirspaceBreach.retainAll(activeFlightIds);
        flightsWithActivePairConflicts.retainAll(activeFlightIds);

        if (flightDataList.size() >= 2) {
            double maxPairRangeM = Math.max(
                    Math.max(horizontalThresholdM + MAX_SUM_HORIZ_PADDING_M, predictedMaxDistanceM),
                    Math.max(criticalHorizontalM, acasRaMaxDistanceM));
            for (int i = 0; i < flightDataList.size(); i++) {
                for (int j = i + 1; j < flightDataList.size(); j++) {
                    FlightWithTelemetry f1 = flightDataList.get(i);
                    FlightWithTelemetry f2 = flightDataList.get(j);
                    if (isGroundOrTerminalPadPhase(f1.telemetry())
                            || isGroundOrTerminalPadPhase(f2.telemetry())) {
                        List<Conflict> openGroundConflicts = openPairByKey.getOrDefault(
                                canonicalPairKey(f1.flight().id(), f2.flight().id()), Collections.emptyList());
                        if (!openGroundConflicts.isEmpty()) {
                            resolvedConflictsCount += resolveScanPairConflicts(
                                    openGroundConflicts,
                                    activeFlights,
                                    "Flight entered ground or terminal pad phase",
                                    -1.0,
                                    -1.0);
                        }
                        continue;
                    }
                    evaluatedPairs++;
                    String pairKey = canonicalPairKey(f1.flight().id(), f2.flight().id());
                    List<Conflict> activeConflicts = openPairByKey.getOrDefault(pairKey, Collections.emptyList());
                    if (activeConflicts.isEmpty()
                            && !pointsWithinHorizontalAabb(
                                    f1.telemetry().latitude(), f1.telemetry().longitude(),
                                    f2.telemetry().latitude(), f2.telemetry().longitude(),
                                    maxPairRangeM)) {
                        recordPersistenceSample(
                                pairKey,
                                f1.flight().id(), f1.telemetry(),
                                f2.flight().id(), f2.telemetry(),
                                null,
                                false);
                        continue;
                    }

                    double f1EffAlt = f1.telemetry().effectiveAltitudeM();
                    double f2EffAlt = f2.telemetry().effectiveAltitudeM();
                    double distVert = Math.abs(f1EffAlt - f2EffAlt);
                    double sumHorizPaddingM = computeSumHorizontalPadding(f1.telemetry(), f2.telemetry());
                    double sumVertPaddingM = computeSumVerticalPadding(f1.telemetry(), f2.telemetry());
                    double effHorizThresholdM = horizontalThresholdM + sumHorizPaddingM;
                    double effVertThresholdM = verticalThresholdM + sumVertPaddingM;
                    CpaResult cpa = calculateCpa(f1.telemetry(), f2.telemetry(), effHorizThresholdM, effVertThresholdM);
                    double distHoriz = cpa.currentDistance();

                    boolean isSeparationLoss = (distHoriz < effHorizThresholdM) && (distVert < effVertThresholdM);
                    boolean isPredictedLoss = cpa.wellClearBreachPredicted()
                            && (cpa.wellClearEntrySec() > 0.0 || cpa.tcpa() > 0.0)
                            && (distHoriz < predictedMaxDistanceM);
                    boolean immediateNmac = isImmediateNmac(distHoriz, distVert);
                    boolean imminentAcasRa = isImminentAcasRa(distHoriz, distVert, cpa);

                    if (isSeparationLoss || isPredictedLoss) {
                        pairLastConflictAt.put(pairKey, Instant.now());
                        int persistenceHits = recordPersistenceSample(
                                pairKey,
                                f1.flight().id(), f1.telemetry(),
                                f2.flight().id(), f2.telemetry(),
                                null,
                                true);
                        ConflictSeverity severity = determinePairSeverity(distHoriz, distVert, isPredictedLoss, cpa);
                        SeraRightOfWayEvaluator.Decision sera = SeraRightOfWayEvaluator.evaluate(
                                SeraRightOfWayEvaluator.participant(f1.flight(), f1.telemetry(), false),
                                SeraRightOfWayEvaluator.participant(f2.flight(), f2.telemetry(), false));
                        ConflictType conflictType = sera.encounterGeometry() != EncounterGeometry.UNKNOWN
                                ? SeraRightOfWayEvaluator.toConflictType(sera.encounterGeometry())
                                : determineConflictType(f1.telemetry().heading(), f2.telemetry().heading());
                        double midLat = (f1.telemetry().latitude() + f2.telemetry().latitude()) / 2.0;
                        double midLon = (f1.telemetry().longitude() + f2.telemetry().longitude()) / 2.0;
                        double midAlt = (f1EffAlt + f2EffAlt) / 2.0;
                        int timeToConflict = Math.max(0, (int) Math.round(cpa.tcpa()));
                        String f1Label = f1.flight().flightNumber() != null && !f1.flight().flightNumber().isBlank()
                                ? f1.flight().flightNumber()
                                : f1.flight().id();
                        String f2Label = f2.flight().flightNumber() != null && !f2.flight().flightNumber().isBlank()
                                ? f2.flight().flightNumber()
                                : f2.flight().id();
                        AcasVerticalPlan acasPlan = imminentAcasRa
                                ? computeCoordinatedVerticalPlan(
                                        f1.flight().id(), f1Label, f1.flight().droneId(), f1EffAlt,
                                        f2.flight().id(), f2Label, f2.flight().droneId(), f2EffAlt, sera, cpa)
                                : null;

                        if (!activeConflicts.isEmpty()) {
                            String primaryConflictId = activeConflicts.getFirst().getId();
                            PairEvaluationOutcome scanUpdate = runInTransactionResult(() -> {
                                boolean alertEsc = false;
                                boolean nmacEsc = false;
                                boolean acasTrig = false;
                                for (Conflict existing : activeConflicts) {
                                    ConflictSeverity prevPeak = existing.getMaxSeverity() != null
                                            ? existing.getMaxSeverity()
                                            : existing.getSeverity();
                                    boolean hadPreviousNmac = isNmacAlreadyDelegated(existing);
                                    boolean crossedHigh = isAlertableSeverity(severity)
                                            && (prevPeak == null || !isAlertableSeverity(prevPeak));
                                    boolean crossedCritical = isCriticalOrEmergency(severity)
                                            && (prevPeak == null || !isCriticalOrEmergency(prevPeak));
                                    if (crossedHigh || crossedCritical) {
                                        alertEsc = true;
                                    }
                                    if (immediateNmac && !hadPreviousNmac) {
                                        nmacEsc = true;
                                        markNmacDelegated(existing);
                                    }
                                    conflictDetectionMapper.updateSeparation(
                                            existing, midLat, midLon, midAlt, distHoriz, distVert, timeToConflict,
                                            severity);
                                    applySeraAndDaaMetadata(existing, sera, sumHorizPaddingM, sumVertPaddingM,
                                            persistenceHits);
                                    if (acasPlan != null && !isAlreadyAcasResolving(existing)) {
                                        conflictDetectionMapper.markAcasResolving(existing, acasPlan.actions());
                                        acasTrig = true;
                                    }
                                    conflictRepository.save(existing);

                                    recordOrderedSnapshot(
                                            existing,
                                            f1.flight().id(), f1.telemetry(),
                                            f2.flight().id(), f2.telemetry(),
                                            distHoriz, distVert, timeToConflict, severity, false);
                                }
                                return new PairEvaluationOutcome(
                                        primaryConflictId, false, alertEsc, nmacEsc, acasTrig);
                            });
                            existingConflictsUpdated += activeConflicts.size();
                            boolean alertEscalated = scanUpdate != null && scanUpdate.shouldAlert();
                            boolean nmacEscalated = scanUpdate != null && scanUpdate.shouldTriggerEmergency();
                            boolean acasTriggered = scanUpdate != null && scanUpdate.shouldExecuteAcas();
                            if (acasTriggered && acasPlan != null) {
                                dispatchAcasAvoidanceCommands(primaryConflictId, acasPlan);
                            }
                            if (alertEscalated) {
                                String alertMsg = buildPairAlertMessage(isSeparationLoss, f2Label, distHoriz, cpa);
                                double breachVal = isSeparationLoss ? distHoriz : cpa.dcpa();
                                String alertMsgKey = isSeparationLoss
                                        ? "ALERT_LOSS_OF_SEPARATION"
                                        : "ALERT_PREDICTED_SEPARATION_LOSS";
                                Map<String, Object> alertMsgParams = buildPairAlertParams(
                                        isSeparationLoss, f2Label, distHoriz, cpa);
                                triggerAlert(
                                        f1.flight().droneId(),
                                        f1.flight().id(),
                                        primaryConflictId,
                                        "CONFLICT_PROXIMITY",
                                        toAlertSeverity(severity),
                                        alertMsg,
                                        breachVal,
                                        horizontalThresholdM,
                                        alertMsgKey,
                                        alertMsgParams);
                            }
                            if (nmacEscalated) {
                                triggerPairNmacAudit(
                                        f1.flight().droneId(), f1.flight().id(), f1Label,
                                        f2.flight().droneId(), f2.flight().id(), f2Label,
                                        primaryConflictId, acasPlan,
                                        f1.telemetry().latitude(), f1.telemetry().longitude(), f1.telemetry().altitude(),
                                        f2.telemetry().latitude(), f2.telemetry().longitude(), f2.telemetry().altitude(),
                                        distHoriz, distVert);
                            }
                            if (alertEscalated || nmacEscalated || acasTriggered) {
                                log.warn(
                                        "CONFLICT ESCALATED: [{} - {}] Conflict {} Between Flight {} ({}) and Flight {} ({}) - Dist: {}m, Vert: {}m",
                                        conflictType.getValue(), severity.getValue(), primaryConflictId,
                                        f1Label, f1.flight().id(),
                                        f2Label, f2.flight().id(),
                                        Math.round(distHoriz), Math.round(distVert));
                            }
                        } else if ((immediateNmac || !isInResolutionGraceWindow(f1.flight().id(), f2.flight().id()))
                                && isPersistenceQualifiedForCreation(pairKey, persistenceHits, isSeparationLoss,
                                        immediateNmac, imminentAcasRa, cpa)) {
                            String hubId = f1.flight().departureHubId() != null
                                    ? f1.flight().departureHubId()
                                    : f2.flight().departureHubId();

                            boolean[] acasFlag = new boolean[1];
                            Conflict newConflict = runInTransactionResult(() -> {
                                Conflict created = conflictDetectionMapper.toEntity(
                                        f1.flight(),
                                        f2.flight(),
                                        conflictType,
                                        severity,
                                        hubId,
                                        midLat,
                                        midLon,
                                        midAlt,
                                        distHoriz,
                                        distVert,
                                        timeToConflict);
                                applySeraAndDaaMetadata(created, sera, sumHorizPaddingM, sumVertPaddingM,
                                        persistenceHits);
                                attachPairConflictMessageMetadata(
                                        created, f1Label, f2Label, distHoriz, distVert, timeToConflict);

                                if (created != null && acasPlan != null) {
                                    conflictDetectionMapper.markAcasResolving(created, acasPlan.actions());
                                    acasFlag[0] = true;
                                }
                                if (created != null && immediateNmac) {
                                    markNmacDelegated(created);
                                }

                                created = conflictRepository.save(created);

                                recordOrderedSnapshot(
                                        created,
                                        f1.flight().id(), f1.telemetry(),
                                        f2.flight().id(), f2.telemetry(),
                                        distHoriz, distVert, timeToConflict, severity, true);
                                return created;
                            });
                            if (newConflict != null) {
                                flightsWithActivePairConflicts.add(f1.flight().id());
                                flightsWithActivePairConflicts.add(f2.flight().id());
                            }
                            boolean acasTriggered = acasFlag[0];
                            newConflictsDetected++;

                            if (acasTriggered && newConflict != null && newConflict.getId() != null && acasPlan != null) {
                                dispatchAcasAvoidanceCommands(newConflict.getId(), acasPlan);
                            }
                            if (isAlertableSeverity(severity) && newConflict != null) {
                                String alertMsg = buildPairAlertMessage(isSeparationLoss, f2Label, distHoriz, cpa);
                                double breachVal = isSeparationLoss ? distHoriz : cpa.dcpa();
                                String alertMsgKey = isSeparationLoss
                                        ? "ALERT_LOSS_OF_SEPARATION"
                                        : "ALERT_PREDICTED_SEPARATION_LOSS";
                                Map<String, Object> alertMsgParams = buildPairAlertParams(
                                        isSeparationLoss, f2Label, distHoriz, cpa);
                                triggerAlert(
                                        f1.flight().droneId(),
                                        f1.flight().id(),
                                        newConflict.getId(),
                                        "CONFLICT_PROXIMITY",
                                        toAlertSeverity(severity),
                                        alertMsg,
                                        breachVal,
                                        horizontalThresholdM,
                                        alertMsgKey,
                                        alertMsgParams);
                            }
                            if (immediateNmac && newConflict != null) {
                                triggerPairNmacAudit(
                                        f1.flight().droneId(), f1.flight().id(), f1Label,
                                        f2.flight().droneId(), f2.flight().id(), f2Label,
                                        newConflict.getId(), acasPlan,
                                        f1.telemetry().latitude(), f1.telemetry().longitude(), f1.telemetry().altitude(),
                                        f2.telemetry().latitude(), f2.telemetry().longitude(), f2.telemetry().altitude(),
                                        distHoriz, distVert);
                            }

                            log.warn(
                                    "CONFLICT DETECTED: [{} - {}] Between Flight {} ({}) and Flight {} ({}) - Dist: {}m, Vert: {}m",
                                    conflictType.getValue(), severity.getValue(),
                                    f1Label, f1.flight().id(),
                                    f2Label, f2.flight().id(),
                                    Math.round(distHoriz), Math.round(distVert));
                        }
                    } else {
                        recordPersistenceSample(
                                pairKey,
                                f1.flight().id(), f1.telemetry(),
                                f2.flight().id(), f2.telemetry(),
                                null,
                                false);
                        if (!activeConflicts.isEmpty()) {
                            boolean horizontallyClear = isHorizontallyClearOfConflict(distHoriz, cpa, sumHorizPaddingM);
                            boolean verticallyClear = isVerticallyClearOfConflict(distVert, cpa, sumVertPaddingM);
                            if (horizontallyClear || verticallyClear) {
                                List<Conflict> clearableConflicts = activeConflicts.stream()
                                        .filter(c -> horizontallyClear || !isAlreadyAcasResolving(c))
                                        .filter(c -> !isWithinHysteresisHold(c))
                                        .toList();
                                if (!clearableConflicts.isEmpty()) {
                                    resolvedConflictsCount += resolveScanPairConflicts(
                                            clearableConflicts,
                                            activeFlights,
                                            "Flights cleared safe separation buffer",
                                            distHoriz,
                                            distVert);
                                }
                            }
                        }
                    }
                }
            }
        }

        return conflictDetectionMapper.toScanResultVm(
                flightDataList.size(),
                evaluatedPairs,
                newConflictsDetected,
                existingConflictsUpdated,
                resolvedConflictsCount,
                ZonedDateTime.now());
    }

    @Override
    public StrategicTrajectoryCheckResultVm checkTrajectory4D(StrategicTrajectoryCheckPostVm request) {
        if (request == null || request.waypoints() == null || request.waypoints().size() < 2) {
            return new StrategicTrajectoryCheckResultVm(true, 0, List.of(),
                    "Trajectory clear (insufficient waypoints for 4D comparison)");
        }

        List<StrategicTrajectoryPointVm> candidatePoints = request.waypoints();
        double speedMps = (request.speedMps() != null && request.speedMps() > 0.5) ? request.speedMps() : 15.0;
        PrecomputedRoute candidateRoute = precomputeRoute(candidatePoints);
        double candidateDist = candidateRoute.totalDistM();
        ZonedDateTime reqStart = request.scheduledDeparture() != null ? request.scheduledDeparture()
                : ZonedDateTime.now();
        ZonedDateTime reqEnd = (request.scheduledArrival() != null && request.scheduledArrival().isAfter(reqStart))
                ? request.scheduledArrival()
                : reqStart.plusSeconds(Math.max(60L, (long) Math.ceil(candidateDist / speedMps)));
        double reqDurSec = Math.max(1e-3, Duration.between(reqStart, reqEnd).toNanos() / 1_000_000_000.0);
        double refLat = 0.5 * (candidateRoute.minLat() + candidateRoute.maxLat());
        double refLon = 0.5 * (candidateRoute.minLon() + candidateRoute.maxLon());
        double metersPerLatDeg = Math.toRadians(1.0) * EARTH_RADIUS_M;
        double metersPerLonDeg = metersPerLatDeg * Math.max(0.01, Math.cos(Math.toRadians(refLat)));
        List<RouteSegment4D> candidateSegments = buildRouteSegments4D(
                candidateRoute, 0.0, reqDurSec, refLat, refLon, metersPerLatDeg, metersPerLonDeg);

        List<FlightBriefVm> existingFlights = fetchAllNonTerminalFlights();
        List<TrajectoryConflictDetailVm> conflicts = new ArrayList<>();
        List<String> preemptedFlightIds = new ArrayList<>();
        double candidateCorridor = request.corridorRadiusM() != null && request.corridorRadiusM() > 0
                ? request.corridorRadiusM()
                : 15.0;
        double candidateAltBuf = request.altitudeBufferM() != null && request.altitudeBufferM() > 0
                ? request.altitudeBufferM()
                : 10.0;
        int candidatePriority = resolveEffectivePriority(request.priority(), request.specialOperation());
        int evaluatedCount = 0;

        for (FlightBriefVm other : existingFlights) {
            if (other == null || other.id() == null) {
                continue;
            }
            if (request.excludeFlightId() != null && request.excludeFlightId().equals(other.id())) {
                continue;
            }
            if (other.status() != null
                    && TERMINAL_FLIGHT_STATUSES.contains(other.status().trim().toLowerCase(Locale.ROOT))) {
                continue;
            }

            ZonedDateTime otherStart = other.scheduledDeparture() != null ? other.scheduledDeparture() : reqStart;
            ZonedDateTime knownOtherEnd = (other.scheduledArrival() != null && other.scheduledArrival().isAfter(otherStart))
                    ? other.scheduledArrival()
                    : null;
            if (knownOtherEnd != null) {
                ZonedDateTime earlyOverlapStart = reqStart.isAfter(otherStart) ? reqStart : otherStart;
                ZonedDateTime earlyOverlapEnd = reqEnd.isBefore(knownOtherEnd) ? reqEnd : knownOtherEnd;
                if (!earlyOverlapEnd.isAfter(earlyOverlapStart)) {
                    continue;
                }
            }

            GeoJsonLineStringVm effectiveRoute = ("diverted".equalsIgnoreCase(other.status())
                    && other.contingencyRoute() != null
                    && other.contingencyRoute().coordinates() != null
                    && other.contingencyRoute().coordinates().size() >= 2)
                            ? other.contingencyRoute()
                            : other.plannedRoute();
            List<StrategicTrajectoryPointVm> otherPoints = extractWaypointsFromPlannedRoute(
                    effectiveRoute, other.cruisingAltitudeM());
            if (otherPoints.size() < 2) {
                continue;
            }

            PrecomputedRoute otherRoute = precomputeRoute(otherPoints);
            double otherDist = otherRoute.totalDistM();
            ZonedDateTime otherEnd = knownOtherEnd != null
                    ? knownOtherEnd
                    : otherStart.plusSeconds(Math.max(60L, (long) Math.ceil(otherDist / 15.0)));

            ZonedDateTime overlapStart = reqStart.isAfter(otherStart) ? reqStart : otherStart;
            ZonedDateTime overlapEnd = reqEnd.isBefore(otherEnd) ? reqEnd : otherEnd;
            if (!overlapEnd.isAfter(overlapStart)) {
                continue;
            }

            double otherCorridor = other.corridorRadiusM() != null && other.corridorRadiusM() > 0
                    ? other.corridorRadiusM()
                    : 15.0;
            double otherAltBuf = other.altitudeBufferM() != null && other.altitudeBufferM() > 0
                    ? other.altitudeBufferM()
                    : 10.0;
            double effectiveHorizM = Math.max(horizontalThresholdM, candidateCorridor + otherCorridor);
            double effectiveVertM = Math.max(verticalThresholdM, candidateAltBuf + otherAltBuf);
            int otherPriority = resolveEffectivePriority(other.priority(), other.specialOperation());

            boolean earlierSubmissionPreemption = candidatePriority == otherPriority
                    && other.status() != null
                    && ("planned".equalsIgnoreCase(other.status().trim())
                            || "scheduled".equalsIgnoreCase(other.status().trim()))
                    && request.submittedAt() != null
                    && other.createdOn() != null
                    && request.submittedAt().isBefore(other.createdOn());
            boolean blocking = candidatePriority <= otherPriority && !earlierSubmissionPreemption;
            String arbitration;
            if (candidatePriority > otherPriority) {
                arbitration = "PREEMPTS_LOWER_PRIORITY";
            } else if (earlierSubmissionPreemption) {
                arbitration = "PREEMPTS_FCFS_EARLIER_SUBMISSION";
            } else if (candidatePriority < otherPriority) {
                arbitration = "BLOCKED_BY_HIGHER_PRIORITY";
            } else {
                arbitration = "BLOCKED_FCFS";
            }

            evaluatedCount++;
            if (!routesOverlapAabb(candidateRoute, otherRoute, effectiveHorizM, effectiveVertM)) {
                continue;
            }

            double otherStartSec = Duration.between(reqStart, otherStart).toNanos() / 1_000_000_000.0;
            double otherEndSec = Duration.between(reqStart, otherEnd).toNanos() / 1_000_000_000.0;
            double ovStartSec = Duration.between(reqStart, overlapStart).toNanos() / 1_000_000_000.0;
            double ovEndSec = Duration.between(reqStart, overlapEnd).toNanos() / 1_000_000_000.0;
            List<RouteSegment4D> otherSegments = buildRouteSegments4D(
                    otherRoute, otherStartSec, otherEndSec, refLat, refLon, metersPerLatDeg, metersPerLonDeg);

            TrajectoryConflictDetailVm worstConflict = findWorstSegmentPairConflict(
                    candidateSegments,
                    otherSegments,
                    ovStartSec,
                    ovEndSec,
                    reqStart,
                    other,
                    effectiveHorizM,
                    effectiveVertM,
                    blocking,
                    arbitration,
                    candidatePriority,
                    otherPriority);

            if (worstConflict != null) {
                conflicts.add(worstConflict);
                if (!blocking) {
                    preemptedFlightIds.add(other.id());
                }
            }
        }

        long blockingCount = conflicts.stream().filter(c -> Boolean.TRUE.equals(c.blocking())).count();
        boolean clear = blockingCount == 0L;
        String recommendation;
        if (clear && preemptedFlightIds.isEmpty()) {
            recommendation = "4D trajectory is clear of all scheduled and active flights.";
        } else if (clear) {
            recommendation = String.format(Locale.US,
                    "4D trajectory cleared with priority preemption over %d lower-priority flight(s).",
                    preemptedFlightIds.size());
        } else {
            recommendation = String.format(Locale.US,
                    "Detected %d blocking strategic 4D conflict(s). Recommend delaying departure by +180s or adjusting cruising altitude by +40m.",
                    blockingCount);
        }
        return new StrategicTrajectoryCheckResultVm(clear, evaluatedCount, conflicts, recommendation,
                List.copyOf(preemptedFlightIds));
    }

    private int resolveEffectivePriority(Integer priority, Boolean specialOperation) {
        int base = priority != null ? Math.max(0, Math.min(100, priority)) : 0;
        return Boolean.TRUE.equals(specialOperation) ? Math.max(100, base) : base;
    }

    private List<FlightBriefVm> fetchAllNonTerminalFlights() {
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?status=planned,scheduled,authorized,active,diverted&limit=0";
            FlightListBriefVm response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(FlightListBriefVm.class);
            return response != null && response.items() != null ? response.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Failed to query scheduled/active flights for 4D deconfliction: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    private List<StrategicTrajectoryPointVm> extractWaypointsFromPlannedRoute(
            GeoJsonLineStringVm route, Double defaultAlt) {
        if (route == null || route.coordinates() == null || route.coordinates().isEmpty()) {
            return List.of();
        }
        double fallbackAlt = defaultAlt != null ? defaultAlt : 50.0;
        List<StrategicTrajectoryPointVm> points = new ArrayList<>();
        for (List<Double> c : route.coordinates()) {
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                double lon = c.get(0);
                double lat = c.get(1);
                double alt = c.size() >= 3 && c.get(2) != null ? c.get(2) : fallbackAlt;
                points.add(new StrategicTrajectoryPointVm(lat, lon, alt));
            }
        }
        return points;
    }

    private PrecomputedRoute precomputeRoute(List<StrategicTrajectoryPointVm> points) {
        int n = points.size();
        double[] cum = new double[n];
        StrategicTrajectoryPointVm first = points.getFirst();
        double minLat = first.lat(), maxLat = first.lat();
        double minLon = first.lon(), maxLon = first.lon();
        double minAlt = first.alt(), maxAlt = first.alt();
        for (int i = 1; i < n; i++) {
            StrategicTrajectoryPointVm prev = points.get(i - 1);
            StrategicTrajectoryPointVm cur = points.get(i);
            cum[i] = cum[i - 1] + calculateHaversineDistance(prev.lat(), prev.lon(), cur.lat(), cur.lon());
            if (cur.lat() < minLat) minLat = cur.lat();
            if (cur.lat() > maxLat) maxLat = cur.lat();
            if (cur.lon() < minLon) minLon = cur.lon();
            if (cur.lon() > maxLon) maxLon = cur.lon();
            if (cur.alt() < minAlt) minAlt = cur.alt();
            if (cur.alt() > maxAlt) maxAlt = cur.alt();
        }
        return new PrecomputedRoute(points, cum, cum[n - 1], minLat, maxLat, minLon, maxLon, minAlt, maxAlt);
    }

    private static boolean routesOverlapAabb(PrecomputedRoute a, PrecomputedRoute b, double horizMarginM, double vertMarginM) {
        if (a.maxAlt() + vertMarginM < b.minAlt() || b.maxAlt() + vertMarginM < a.minAlt()) return false;
        double latPadDeg = (horizMarginM / METERS_PER_DEGREE_CONSERVATIVE) + 1e-6;
        if (a.maxLat() + latPadDeg < b.minLat() || b.maxLat() + latPadDeg < a.minLat()) return false;
        double maxAbsLat = Math.max(Math.max(Math.abs(a.minLat()), Math.abs(a.maxLat())), Math.max(Math.abs(b.minLat()), Math.abs(b.maxLat())));
        if (maxAbsLat >= 89.0 || Math.abs(a.minLon() - b.maxLon()) > 180.0 || Math.abs(b.minLon() - a.maxLon()) > 180.0) return true;
        double lonPadDeg = (horizMarginM / (METERS_PER_DEGREE_CONSERVATIVE * Math.max(0.01, Math.cos(Math.toRadians(maxAbsLat))))) + 1e-6;
        return !(a.maxLon() + lonPadDeg < b.minLon() || b.maxLon() + lonPadDeg < a.minLon());
    }

    private static boolean pointsWithinHorizontalAabb(double lat1, double lon1, double lat2, double lon2, double maxDistM) {
        double latPadDeg = (maxDistM / METERS_PER_DEGREE_CONSERVATIVE) + 1e-6;
        if (Math.abs(lat1 - lat2) > latPadDeg) return false;
        double maxAbsLat = Math.max(Math.abs(lat1), Math.abs(lat2));
        if (maxAbsLat >= 89.0) return true;
        double dLon = Math.abs(lon1 - lon2);
        if (dLon > 180.0) dLon = 360.0 - dLon;
        double lonPadDeg = (maxDistM / (METERS_PER_DEGREE_CONSERVATIVE * Math.max(0.01, Math.cos(Math.toRadians(maxAbsLat))))) + 1e-6;
        return dLon <= lonPadDeg;
    }

    private List<RouteSegment4D> buildRouteSegments4D(
            PrecomputedRoute route,
            double startSec,
            double endSec,
            double refLat,
            double refLon,
            double metersPerLatDeg,
            double metersPerLonDeg) {
        List<StrategicTrajectoryPointVm> points = route.points();
        double duration = endSec - startSec;
        if (points.isEmpty() || duration <= 0.0) {
            return List.of();
        }
        if (points.size() == 1) {
            StrategicTrajectoryPointVm p = points.getFirst();
            double x = normalizeDeltaLon(p.lon() - refLon) * metersPerLonDeg;
            double y = (p.lat() - refLat) * metersPerLatDeg;
            return List.of(new RouteSegment4D(
                    startSec, endSec, x, y, p.alt(), 0.0, 0.0, 0.0, p.lat(), p.lon(), 0.0, 0.0));
        }
        if (route.totalDistM() <= 0.001) {
            double totalVert = 0.0;
            for (int i = 0; i < points.size() - 1; i++) {
                totalVert += Math.abs(points.get(i + 1).alt() - points.get(i).alt());
            }
            if (totalVert <= 0.001) {
                StrategicTrajectoryPointVm p = points.getFirst();
                double x = normalizeDeltaLon(p.lon() - refLon) * metersPerLonDeg;
                double y = (p.lat() - refLat) * metersPerLatDeg;
                return List.of(new RouteSegment4D(
                        startSec, endSec, x, y, p.alt(), 0.0, 0.0, 0.0, p.lat(), p.lon(), 0.0, 0.0));
            }
            List<RouteSegment4D> vertSegs = new ArrayList<>(points.size() - 1);
            double accVert = 0.0;
            for (int i = 0; i < points.size() - 1; i++) {
                StrategicTrajectoryPointVm p1 = points.get(i);
                StrategicTrajectoryPointVm p2 = points.get(i + 1);
                double segVert = Math.abs(p2.alt() - p1.alt());
                if (segVert <= 1e-6) {
                    continue;
                }
                double t0 = startSec + duration * (accVert / totalVert);
                accVert += segVert;
                double t1 = startSec + duration * (accVert / totalVert);
                double dt = t1 - t0;
                if (dt <= 1e-9) {
                    continue;
                }
                double x0 = normalizeDeltaLon(p1.lon() - refLon) * metersPerLonDeg;
                double y0 = (p1.lat() - refLat) * metersPerLatDeg;
                vertSegs.add(new RouteSegment4D(
                        t0, t1, x0, y0, p1.alt(),
                        0.0, 0.0, (p2.alt() - p1.alt()) / dt,
                        p1.lat(), p1.lon(), 0.0, 0.0));
            }
            return vertSegs;
        }

        double[] cum = route.cumulativeDistM();
        double totalDist = route.totalDistM();
        List<RouteSegment4D> segments = new ArrayList<>(points.size() - 1);
        for (int i = 0; i < points.size() - 1; i++) {
            double segLen = cum[i + 1] - cum[i];
            if (segLen <= 0.001) {
                continue;
            }
            double t0 = startSec + duration * (cum[i] / totalDist);
            double t1 = startSec + duration * (cum[i + 1] / totalDist);
            double dt = t1 - t0;
            if (dt <= 1e-9) {
                continue;
            }
            StrategicTrajectoryPointVm p1 = points.get(i);
            StrategicTrajectoryPointVm p2 = points.get(i + 1);
            double x0 = normalizeDeltaLon(p1.lon() - refLon) * metersPerLonDeg;
            double y0 = (p1.lat() - refLat) * metersPerLatDeg;
            double dLonStep = normalizeDeltaLon(p2.lon() - p1.lon());
            double x1 = x0 + dLonStep * metersPerLonDeg;
            double y1 = (p2.lat() - refLat) * metersPerLatDeg;
            segments.add(new RouteSegment4D(
                    t0, t1,
                    x0, y0, p1.alt(),
                    (x1 - x0) / dt, (y1 - y0) / dt, (p2.alt() - p1.alt()) / dt,
                    p1.lat(), p1.lon(),
                    (p2.lat() - p1.lat()) / dt, dLonStep / dt));
        }
        return segments;
    }

    private TrajectoryConflictDetailVm findWorstSegmentPairConflict(
            List<RouteSegment4D> candidateSegments,
            List<RouteSegment4D> otherSegments,
            double ovStartSec,
            double ovEndSec,
            ZonedDateTime reqStart,
            FlightBriefVm other,
            double effectiveHorizM,
            double effectiveVertM,
            boolean blocking,
            String arbitration,
            int candidatePriority,
            int otherPriority) {
        int i = 0;
        int j = 0;
        int n1 = candidateSegments.size();
        int n2 = otherSegments.size();
        TrajectoryConflictDetailVm worstConflict = null;
        double minCombinedDist = Double.MAX_VALUE;
        // Pad the ENU quadratic filter slightly to absorb cos(lat) variation across long routes,
        // then verify exact Haversine separation at the closed-form minimizer (< 1 cm precision).
        double rEnuM = effectiveHorizM * 1.005 + 0.1;

        while (i < n1 && j < n2) {
            RouteSegment4D s1 = candidateSegments.get(i);
            RouteSegment4D s2 = otherSegments.get(j);
            double tA = Math.max(ovStartSec, Math.max(s1.tStart(), s2.tStart()));
            double tB = Math.min(ovEndSec, Math.min(s1.tEnd(), s2.tEnd()));
            if (tB >= tA) {
                double du = tB - tA;
                double dt1Start = tA - s1.tStart();
                double dt2Start = tA - s2.tStart();
                double rx = (s2.x0() + s2.vx() * dt2Start) - (s1.x0() + s1.vx() * dt1Start);
                double ry = (s2.y0() + s2.vy() * dt2Start) - (s1.y0() + s1.vy() * dt1Start);
                double rz = (s2.z0() + s2.vz() * dt2Start) - (s1.z0() + s1.vz() * dt1Start);
                double vx = s2.vx() - s1.vx();
                double vy = s2.vy() - s1.vy();
                double vz = s2.vz() - s1.vz();

                double uZIn;
                double uZOut;
                boolean vertValid = true;
                if (Math.abs(vz) < 1e-9) {
                    if (Math.abs(rz) >= effectiveVertM) {
                        vertValid = false;
                        uZIn = 0.0;
                        uZOut = -1.0;
                    } else {
                        uZIn = 0.0;
                        uZOut = du;
                    }
                } else {
                    double tz1 = (-effectiveVertM - rz) / vz;
                    double tz2 = (effectiveVertM - rz) / vz;
                    uZIn = Math.max(0.0, Math.min(tz1, tz2));
                    uZOut = Math.min(du, Math.max(tz1, tz2));
                    if (uZIn > uZOut || (uZIn == uZOut && Math.abs(rz + vz * uZIn) >= effectiveVertM)) {
                        vertValid = false;
                    }
                }

                if (vertValid) {
                    double a = vx * vx + vy * vy;
                    double bHalf = rx * vx + ry * vy;
                    double c = rx * rx + ry * ry - rEnuM * rEnuM;
                    double uHIn;
                    double uHOut;
                    boolean horizValid = true;
                    if (a < 1e-9) {
                        if (c >= 0.0) {
                            horizValid = false;
                            uHIn = 0.0;
                            uHOut = -1.0;
                        } else {
                            uHIn = 0.0;
                            uHOut = du;
                        }
                    } else {
                        double disc = bHalf * bHalf - a * c;
                        if (disc < 0.0) {
                            horizValid = false;
                            uHIn = 0.0;
                            uHOut = -1.0;
                        } else {
                            double sqrtDisc = Math.sqrt(disc);
                            uHIn = Math.max(0.0, (-bHalf - sqrtDisc) / a);
                            uHOut = Math.min(du, (-bHalf + sqrtDisc) / a);
                        }
                    }

                    if (horizValid) {
                        double uLo = Math.max(uZIn, uHIn);
                        double uHi = Math.min(uZOut, uHOut);
                        if (uLo <= uHi) {
                            double qA = a + 25.0 * vz * vz;
                            double qB = bHalf + 25.0 * rz * vz;
                            double uOpt = qA > 1e-12 ? Math.max(uLo, Math.min(uHi, -qB / qA)) : uLo;
                            SegmentConflictCandidate candidate = evaluateExactSegmentInstant(
                                    s1, s2, tA + uOpt, effectiveHorizM, effectiveVertM);
                            if (candidate == null && uLo < uHi) {
                                double eps = Math.min(1e-3, 0.5 * (uHi - uLo));
                                if (uOpt <= uLo) {
                                    candidate = evaluateExactSegmentInstant(
                                            s1, s2, tA + uLo + eps, effectiveHorizM, effectiveVertM);
                                } else if (uOpt >= uHi) {
                                    candidate = evaluateExactSegmentInstant(
                                            s1, s2, tA + uHi - eps, effectiveHorizM, effectiveVertM);
                                }
                                if (candidate == null && a >= 1e-9) {
                                    double uHOpt = Math.max(uLo, Math.min(uHi, -bHalf / a));
                                    if (uHOpt <= uLo) {
                                        uHOpt = uLo + eps;
                                    } else if (uHOpt >= uHi) {
                                        uHOpt = uHi - eps;
                                    }
                                    candidate = evaluateExactSegmentInstant(
                                            s1, s2, tA + uHOpt, effectiveHorizM, effectiveVertM);
                                }
                                if (candidate == null) {
                                    candidate = evaluateExactSegmentInstant(
                                            s1, s2, tA + 0.5 * (uLo + uHi), effectiveHorizM, effectiveVertM);
                                }
                            }
                            if (candidate != null && candidate.combinedDist() < minCombinedDist) {
                                minCombinedDist = candidate.combinedDist();
                                ZonedDateTime sampleTime = reqStart.plusNanos(
                                        Math.round(candidate.timeSec() * 1_000_000_000.0));
                                ConflictSeverity sev = determineSeverity(candidate.distHoriz(), candidate.distVert());
                                worstConflict = new TrajectoryConflictDetailVm(
                                        other.id(),
                                        other.flightNumber(),
                                        Math.round(candidate.distHoriz() * 10.0) / 10.0,
                                        Math.round(candidate.distVert() * 10.0) / 10.0,
                                        sampleTime,
                                        candidate.midLat(),
                                        candidate.midLon(),
                                        candidate.midAlt(),
                                        sev.getValue(),
                                        String.format(Locale.US,
                                                "Predicted 4D Volume4D overlap with %s at %s (horiz=%.1fm < %.0fm, vert=%.1fm < %.0fm; %s)",
                                                other.flightNumber() != null ? other.flightNumber() : other.id(),
                                                sampleTime, candidate.distHoriz(), effectiveHorizM,
                                                candidate.distVert(), effectiveVertM, arbitration),
                                        blocking,
                                        arbitration,
                                        candidatePriority,
                                        otherPriority);
                            }
                        }
                    }
                }
            }
            if (s1.tEnd() <= s2.tEnd()) {
                i++;
            } else {
                j++;
            }
        }
        return worstConflict;
    }

    private SegmentConflictCandidate evaluateExactSegmentInstant(
            RouteSegment4D s1,
            RouteSegment4D s2,
            double tSec,
            double effectiveHorizM,
            double effectiveVertM) {
        double dt1 = tSec - s1.tStart();
        double dt2 = tSec - s2.tStart();
        double lat1 = s1.lat0() + s1.latRate() * dt1;
        double lon1 = normalizeLon(s1.lon0() + s1.lonRate() * dt1);
        double alt1 = s1.z0() + s1.vz() * dt1;
        double lat2 = s2.lat0() + s2.latRate() * dt2;
        double lon2 = normalizeLon(s2.lon0() + s2.lonRate() * dt2);
        double alt2 = s2.z0() + s2.vz() * dt2;
        double distVert = Math.abs(alt1 - alt2);
        if (distVert >= effectiveVertM) {
            return null;
        }
        double distHoriz = calculateHaversineDistance(lat1, lon1, lat2, lon2);
        if (distHoriz >= effectiveHorizM) {
            return null;
        }
        double midLon = normalizeLon(lon1 + 0.5 * normalizeDeltaLon(lon2 - lon1));
        return new SegmentConflictCandidate(
                tSec,
                distHoriz,
                distVert,
                Math.hypot(distHoriz, distVert * 5.0),
                0.5 * (lat1 + lat2),
                midLon,
                0.5 * (alt1 + alt2));
    }

    private static double normalizeDeltaLon(double dLon) {
        double wrapped = ((dLon + 540.0) % 360.0) - 180.0;
        return wrapped <= -180.0 ? 180.0 : wrapped;
    }

    private static double normalizeLon(double lon) {
        double wrapped = ((lon + 540.0) % 360.0) - 180.0;
        return wrapped <= -180.0 ? 180.0 : wrapped;
    }

    private <T> T runInTransactionResult(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    private void recordOrderedSnapshot(
            Conflict conflict,
            String flightAId,
            TelemetryBriefVm telA,
            String flightBId,
            TelemetryBriefVm telB,
            double distHoriz,
            double distVert,
            int timeToConflict,
            ConflictSeverity severity,
            boolean forceRecord) {
        if (!shouldRecordSnapshot(conflict != null ? conflict.getId() : null, severity, forceRecord)) {
            return;
        }
        boolean reversed = conflict != null
                && conflict.getPrimaryFlightId() != null
                && flightBId != null
                && conflict.getPrimaryFlightId().equals(flightBId)
                && !conflict.getPrimaryFlightId().equals(flightAId);
        TelemetryBriefVm primaryTel = reversed ? telB : telA;
        TelemetryBriefVm secondaryTel = reversed ? telA : telB;
        conflictSnapshotService.recordSnapshot(
                conflict,
                primaryTel.latitude(), primaryTel.longitude(), primaryTel.altitude(),
                secondaryTel.latitude(), secondaryTel.longitude(), secondaryTel.altitude(),
                distHoriz, distVert, timeToConflict, severity);
    }

    private boolean shouldRecordSnapshot(String conflictId, ConflictSeverity severity, boolean forceRecord) {
        if (conflictId == null || conflictId.isBlank()) {
            return true;
        }
        long nowMs = System.currentTimeMillis();
        boolean[] record = new boolean[1];
        lastSnapshotByConflict.compute(conflictId, (id, prev) -> {
            if (forceRecord || prev == null || prev.severity() != severity || (nowMs - prev.recordedAtMs()) >= SNAPSHOT_MIN_INTERVAL_MS) {
                record[0] = true;
                return new SnapshotThrottleState(nowMs, severity);
            }
            return prev;
        });
        return record[0];
    }

    private record EffectiveAirspaceBreach(
            String zoneId,
            String zoneUuidOrNull,
            ConflictSeverity severity,
            String description,
            String alertMessage,
            Double thresholdAltitude,
            String messageKey,
            Map<String, Object> messageParams,
            String alertMessageKey,
            Map<String, Object> alertMessageParams) {
    }

    private EffectiveAirspaceBreach extractEffectiveAirspaceViolation(
            AirspaceCheckResponseVm check,
            FlightBriefVm flight,
            TelemetryBriefVm telemetry,
            String fallbackFlightLabel) {
        if (check == null || check.safe() || check.violations() == null || check.violations().isEmpty()) {
            return null;
        }
        String flightLabel = (flight != null && flight.flightNumber() != null && !flight.flightNumber().isBlank())
                ? flight.flightNumber()
                : fallbackFlightLabel;
        String safeFlightLabel = flightLabel != null && !flightLabel.isBlank() ? flightLabel : "unknown";

        EffectiveAirspaceBreach selected = null;
        for (Object raw : check.violations()) {
            if (raw instanceof Map<?, ?> map) {
                String zoneId = map.get("zoneId") != null ? map.get("zoneId").toString().trim() : null;
                String zoneType = map.get("zoneType") != null ? map.get("zoneType").toString().trim() : "";
                String sevRaw = map.get("severity") != null ? map.get("severity").toString().trim() : "";
                String reason = map.get("reason") != null ? map.get("reason").toString().trim() : "";
                Double ceiling = map.get("altitudeCeiling") instanceof Number n ? n.doubleValue() : null;
                Double floor = map.get("altitudeFloor") instanceof Number n ? n.doubleValue() : null;

                boolean isCorridorFloorWarning = "hub_corridor".equalsIgnoreCase(zoneType)
                        && reason.toLowerCase(Locale.ROOT).contains("below floor limit");
                if (isCorridorFloorWarning && isAuthorizedTerminalVerticalPhase(flight, telemetry)) {
                    continue;
                }

                boolean isCriticalZone = "critical".equalsIgnoreCase(sevRaw)
                        || "no_fly_zone".equalsIgnoreCase(zoneType)
                        || "prohibited".equalsIgnoreCase(zoneType)
                        || "emergency_exclusion".equalsIgnoreCase(zoneType);
                ConflictSeverity mappedSeverity = isCriticalZone ? ConflictSeverity.CRITICAL : ConflictSeverity.HIGH;
                String description = !reason.isBlank()
                        ? String.format("Flight %s: %s", flightLabel, reason)
                        : String.format("Airspace breach detected for flight %s into restricted zone", flightLabel);
                String alertMessage = isCriticalZone
                        ? "Flight breached restricted airspace zone"
                        : (!reason.isBlank() ? reason : "Flight violated airspace altitude or boundary rule");
                Double threshold = reason.toLowerCase(Locale.ROOT).contains("below floor")
                        ? floor
                        : ceiling;
                String dbZoneUuid = (zoneId != null && zoneId.length() <= 36) ? zoneId : null;

                String msgKey = !reason.isBlank() ? "CONFLICT_AIRSPACE_BREACH_REASON" : "CONFLICT_AIRSPACE_BREACH";
                Map<String, Object> msgParams = !reason.isBlank()
                        ? Map.of("flight", safeFlightLabel, "reason", reason)
                        : Map.of("flight", safeFlightLabel);
                String alertMsgKey = isCriticalZone
                        ? "ALERT_AIRSPACE_BREACH_CRITICAL"
                        : (reason.isBlank() ? "ALERT_AIRSPACE_VIOLATION_DEFAULT" : null);

                EffectiveAirspaceBreach candidate = new EffectiveAirspaceBreach(
                        zoneId, dbZoneUuid, mappedSeverity, description, alertMessage, threshold,
                        msgKey, msgParams, alertMsgKey, Map.of());
                if (selected == null || (mappedSeverity == ConflictSeverity.CRITICAL
                        && selected.severity() != ConflictSeverity.CRITICAL)) {
                    selected = candidate;
                }
            } else if (raw instanceof String str && !str.isBlank()) {
                String trimmed = str.trim();
                String dbZoneUuid = trimmed.length() <= 36 ? trimmed : null;
                return new EffectiveAirspaceBreach(
                        trimmed,
                        dbZoneUuid,
                        ConflictSeverity.CRITICAL,
                        String.format("Airspace breach detected for flight %s into restricted zone", flightLabel),
                        "Flight breached restricted airspace zone",
                        120.0,
                        "CONFLICT_AIRSPACE_BREACH",
                        Map.of("flight", safeFlightLabel),
                        "ALERT_AIRSPACE_BREACH_CRITICAL",
                        Map.of());
            }
        }
        return selected;
    }

    private boolean isAuthorizedTerminalVerticalPhase(FlightBriefVm flight, TelemetryBriefVm telemetry) {
        if (telemetry == null || telemetry.latitude() == null || telemetry.longitude() == null) {
            return false;
        }
        String mode = telemetry.flightMode() != null ? telemetry.flightMode().trim().toUpperCase(Locale.ROOT) : "";
        boolean isVerticalMode = "TAKEOFF".equals(mode)
                || "LANDING".equals(mode)
                || "RTL".equals(mode)
                || "DIVERT".equals(mode)
                || "LANDED".equals(mode)
                || (telemetry.effectiveAltitudeM() != null && telemetry.effectiveAltitudeM() <= 2.0);
        if (!isVerticalMode) {
            return false;
        }
        if (flight == null || flight.plannedRoute() == null) {
            return true;
        }
        List<StrategicTrajectoryPointVm> pts = extractWaypointsFromPlannedRoute(
                flight.plannedRoute(), flight.cruisingAltitudeM());
        if (pts.isEmpty()) {
            return true;
        }
        StrategicTrajectoryPointVm dep = pts.getFirst();
        StrategicTrajectoryPointVm arr = pts.getLast();
        double distDep = calculateHaversineDistance(
                telemetry.latitude(), telemetry.longitude(), dep.lat(), dep.lon());
        double distArr = calculateHaversineDistance(
                telemetry.latitude(), telemetry.longitude(), arr.lat(), arr.lon());
        return distDep <= 180.0 || distArr <= 180.0;
    }

    private CachedActiveFlights fetchActiveFlightsCachedSnapshot() {
        CachedActiveFlights cached = activeFlightsCache.get();
        long nowMs = System.currentTimeMillis();
        if (cached != null && (nowMs - cached.fetchedAtMs()) < ACTIVE_FLIGHTS_CACHE_TTL_MS) {
            return cached;
        }
        if (cached != null && !activeFlightsRefreshLock.tryLock()) {
            return cached;
        }
        if (cached == null) {
            activeFlightsRefreshLock.lock();
        }
        try {
            CachedActiveFlights rechecked = activeFlightsCache.get();
            if (rechecked != null && (System.currentTimeMillis() - rechecked.fetchedAtMs()) < ACTIVE_FLIGHTS_CACHE_TTL_MS) {
                return rechecked;
            }
            return fetchActiveFlightsWithFallback(rechecked);
        } finally {
            activeFlightsRefreshLock.unlock();
        }
    }

    private List<FlightBriefVm> fetchActiveFlights() {
        return fetchActiveFlightsWithFallback(null).flights();
    }

    private CachedActiveFlights fetchActiveFlightsWithFallback(CachedActiveFlights stale) {
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?status=active,diverted&limit=0";
            FlightListBriefVm response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(FlightListBriefVm.class);
            List<FlightBriefVm> items = response != null && response.items() != null
                    ? response.items()
                    : Collections.emptyList();
            Map<String, FlightBriefVm> byId = new LinkedHashMap<>(Math.max(16, items.size() * 2));
            for (FlightBriefVm item : items) {
                if (item != null && item.id() != null) {
                    byId.putIfAbsent(item.id(), item);
                }
            }
            CachedActiveFlights fresh = new CachedActiveFlights(
                    items, Collections.unmodifiableMap(byId), System.currentTimeMillis());
            activeFlightsCache.set(fresh);
            return fresh;
        } catch (Exception ex) {
            log.warn("Failed to query active flights from flight service: {}", ex.getMessage());
            if (stale != null && (System.currentTimeMillis() - stale.fetchedAtMs()) < ACTIVE_FLIGHTS_STALE_MAX_MS) {
                return stale;
            }
            return new CachedActiveFlights(Collections.emptyList(), Collections.emptyMap(), 0L);
        }
    }

    private void cacheLatestTelemetry(String flightId, TelemetryBriefVm telemetry) {
        if (flightId == null || telemetry == null) {
            return;
        }
        Instant now = Instant.now();
        if (latestTelemetryCache.size() >= MAX_CACHED_TELEMETRY_FLIGHTS
                && !latestTelemetryCache.containsKey(flightId)) {
            Instant cutoff = now.minusSeconds(TELEMETRY_CACHE_TTL_SECONDS);
            List<String> expiredKeys = new ArrayList<>();
            for (Map.Entry<String, CachedTelemetry> entry : latestTelemetryCache.entrySet()) {
                if (entry.getValue() == null || entry.getValue().cachedAt().isBefore(cutoff)) {
                    expiredKeys.add(entry.getKey());
                }
            }
            for (String expiredKey : expiredKeys) {
                latestTelemetryCache.remove(expiredKey);
                removeFlightFromSpatialGrid(expiredKey);
            }
            if (latestTelemetryCache.size() >= MAX_CACHED_TELEMETRY_FLIGHTS) {
                List<Map.Entry<String, Instant>> snapshot = new ArrayList<>(latestTelemetryCache.size());
                for (Map.Entry<String, CachedTelemetry> entry : latestTelemetryCache.entrySet()) {
                    CachedTelemetry val = entry.getValue();
                    if (val != null && val.cachedAt() != null) {
                        snapshot.add(Map.entry(entry.getKey(), val.cachedAt()));
                    }
                }
                snapshot.sort(Map.Entry.comparingByValue());
                int evictCount = Math.max(1, Math.min(snapshot.size(), MAX_CACHED_TELEMETRY_FLIGHTS / 5));
                for (int i = 0; i < evictCount; i++) {
                    String evictedKey = snapshot.get(i).getKey();
                    latestTelemetryCache.remove(evictedKey);
                    removeFlightFromSpatialGrid(evictedKey);
                }
            }
        }
        latestTelemetryCache.put(flightId, new CachedTelemetry(telemetry, now));
        if (telemetry.latitude() != null && telemetry.longitude() != null) {
            updateSpatialGrid(flightId, telemetry.latitude(), telemetry.longitude());
        } else {
            removeFlightFromSpatialGrid(flightId);
        }
    }

    private void retainActiveTelemetryEntries(Set<String> activeFlightIds) {
        List<String> toRemove = new ArrayList<>();
        for (String key : latestTelemetryCache.keySet()) {
            if (!activeFlightIds.contains(key)) {
                toRemove.add(key);
            }
        }
        for (String key : toRemove) {
            latestTelemetryCache.remove(key);
            removeFlightFromSpatialGrid(key);
        }
    }

    private double resolveSpatialCellDegLat() {
        double cellSizeM = Math.max(
                Math.max(1000.0, predictedMaxDistanceM),
                Math.max(horizontalThresholdM + MAX_SUM_HORIZ_PADDING_M, acasRaMaxDistanceM));
        return cellSizeM / METERS_PER_DEGREE_CONSERVATIVE;
    }

    private static long packCellKey(int gx, int gy) {
        return (((long) gx) << 32) | (gy & 0xFFFFFFFFL);
    }

    private long spatialCellKey(double lat, double lon) {
        double cellDegLat = resolveSpatialCellDegLat();
        double cellDegLon = 2.0 * cellDegLat;
        int gy = (int) Math.floor(lat / cellDegLat);
        int gx = (int) Math.floor(lon / cellDegLon);
        return packCellKey(gx, gy);
    }

    private void updateSpatialGrid(String flightId, double lat, double lon) {
        long newCell = spatialCellKey(lat, lon);
        Long prevCell = flightSpatialCell.put(flightId, newCell);
        if (prevCell != null && prevCell.longValue() == newCell) {
            return;
        }
        if (prevCell != null) {
            removeFlightFromGridCell(flightId, prevCell);
        }
        telemetrySpatialGrid.compute(newCell, (k, set) -> {
            Set<String> target = (set != null) ? set : ConcurrentHashMap.newKeySet();
            target.add(flightId);
            return target;
        });
    }

    private void removeFlightFromGridCell(String flightId, Long cellKey) {
        if (cellKey == null) {
            return;
        }
        telemetrySpatialGrid.computeIfPresent(cellKey, (k, set) -> {
            set.remove(flightId);
            return set.isEmpty() ? null : set;
        });
    }

    private void removeFlightFromSpatialGrid(String flightId) {
        Long prevCell = flightSpatialCell.remove(flightId);
        if (prevCell != null) {
            removeFlightFromGridCell(flightId, prevCell);
        }
    }

    private void clearSpatialGrid() {
        telemetrySpatialGrid.clear();
        flightSpatialCell.clear();
    }

    private Set<String> collectSpatialCandidates(
            double lat,
            double lon,
            String selfFlightId,
            Set<String> activePartnerFlightIds,
            List<FlightBriefVm> activeFlights) {
        Set<String> candidates = new LinkedHashSet<>();
        if (Math.abs(lat) > 85.0 || Math.abs(lon) > 179.0) {
            for (FlightBriefVm flight : activeFlights) {
                if (flight != null && flight.id() != null && !flight.id().equals(selfFlightId)) {
                    candidates.add(flight.id());
                }
            }
            return candidates;
        }
        double cellDegLat = resolveSpatialCellDegLat();
        double cellDegLon = 2.0 * cellDegLat;
        int baseGy = (int) Math.floor(lat / cellDegLat);
        int baseGx = (int) Math.floor(lon / cellDegLon);
        int lonSpan = Math.abs(lat) <= 60.0
                ? 1
                : (int) Math.ceil(1.0 / Math.max(0.05, 2.0 * Math.cos(Math.toRadians(Math.abs(lat)))));
        for (int dx = -lonSpan; dx <= lonSpan; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                Set<String> bucket = telemetrySpatialGrid.get(packCellKey(baseGx + dx, baseGy + dy));
                if (bucket != null) {
                    for (String id : bucket) {
                        if (!selfFlightId.equals(id)) {
                            candidates.add(id);
                        }
                    }
                }
            }
        }
        if (activePartnerFlightIds != null && !activePartnerFlightIds.isEmpty()) {
            for (String partnerId : activePartnerFlightIds) {
                if (partnerId != null && !selfFlightId.equals(partnerId)) {
                    candidates.add(partnerId);
                }
            }
        }
        return candidates;
    }

    private TelemetryBriefVm getCachedOrFetchLatestTelemetry(String flightId) {
        CachedTelemetry cached = latestTelemetryCache.get(flightId);
        if (cached != null && !cached.cachedAt().isBefore(Instant.now().minusSeconds(TELEMETRY_CACHE_TTL_SECONDS))) {
            return cached.telemetry();
        }
        TelemetryBriefVm fetched = fetchLatestTelemetry(flightId);
        if (fetched != null) {
            cacheLatestTelemetry(flightId, fetched);
        }
        return fetched;
    }

    private Map<String, TelemetryBriefVm> fetchActiveTelemetryByFlight() {
        try {
            String url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active";
            List<TelemetryBriefVm> activeList = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (activeList == null || activeList.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<String, TelemetryBriefVm> byFlight = new LinkedHashMap<>();
            for (TelemetryBriefVm t : activeList) {
                if (t != null && t.flightId() != null && !t.flightId().isBlank()) {
                    byFlight.putIfAbsent(t.flightId().trim(), t);
                }
            }
            return byFlight;
        } catch (Exception ex) {
            log.debug("Could not batch-fetch active telemetry: {}", ex.getMessage());
            return Collections.emptyMap();
        }
    }

    private TelemetryBriefVm fetchLatestTelemetry(String flightId) {
        try {
            String url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/" + flightId + "/latest";
            return restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(TelemetryBriefVm.class);
        } catch (Exception ex) {
            log.debug("No latest telemetry record for flight {}: {}", flightId, ex.getMessage());
            return null;
        }
    }

    private List<AirspaceCheckResponseVm> checkAirspaceComplianceBatch(List<FlightWithTelemetry> flightDataList) {
        if (flightDataList.size() <= 1) {
            List<AirspaceCheckResponseVm> single = new ArrayList<>(flightDataList.size());
            for (FlightWithTelemetry ft : flightDataList) {
                single.add(checkAirspaceCompliance(ft.flight().id(), ft.telemetry()));
            }
            return single;
        }
        SecurityContext sc = SecurityContextHolder.getContext();
        LocaleContext lc = LocaleContextHolder.getLocaleContext();
        List<Future<AirspaceCheckResponseVm>> futures = new ArrayList<>(flightDataList.size());
        List<AirspaceCheckResponseVm> results = new ArrayList<>(flightDataList.size());
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (FlightWithTelemetry ft : flightDataList) {
                futures.add(executor.submit(() -> {
                    SecurityContextHolder.setContext(sc);
                    LocaleContextHolder.setLocaleContext(lc);
                    try {
                        return checkAirspaceCompliance(ft.flight().id(), ft.telemetry());
                    } finally {
                        SecurityContextHolder.clearContext();
                        LocaleContextHolder.resetLocaleContext();
                    }
                }));
            }
            for (Future<AirspaceCheckResponseVm> future : futures) {
                try {
                    results.add(future.get());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    results.add(null);
                } catch (ExecutionException ee) {
                    log.debug("Parallel airspace check failed: {}", ee.getCause() != null ? ee.getCause().getMessage() : ee.getMessage());
                    results.add(null);
                }
            }
        }
        return results;
    }

    private AirspaceCheckResponseVm checkAirspaceCompliance(TelemetryBriefVm telemetry) {
        return checkAirspaceCompliance(telemetry != null ? telemetry.flightId() : null, telemetry);
    }

    private AirspaceCheckResponseVm checkAirspaceCompliance(String flightId, TelemetryBriefVm telemetry) {
        if (telemetry == null || telemetry.latitude() == null || telemetry.longitude() == null) {
            return null;
        }
        Double effAlt = telemetry.effectiveAltitudeM();
        String cacheKey = (flightId != null && !flightId.isBlank()) ? flightId : null;
        if (cacheKey != null && effAlt != null) {
            CachedAirspaceCheck cached = airspaceCheckCache.get(cacheKey);
            long nowMs = System.currentTimeMillis();
            if (cached != null && cached.response() != null && cached.response().safe()
                    && (nowMs - cached.checkedAtMs()) < AIRSPACE_CACHE_TTL_MS
                    && Math.abs(effAlt - cached.alt()) < AIRSPACE_CACHE_MAX_VERT_DELTA_M
                    && calculateHaversineDistance(cached.lat(), cached.lon(), telemetry.latitude(), telemetry.longitude()) < AIRSPACE_CACHE_MAX_HORIZ_DELTA_M) {
                return cached.response();
            }
        }
        try {
            String url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check";
            AirspaceCheckResponseVm response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AirspaceCheckPostVm(telemetry.latitude(), telemetry.longitude(), effAlt))
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
            if (cacheKey != null && response != null) {
                if (response.safe() && effAlt != null) {
                    airspaceCheckCache.put(cacheKey, new CachedAirspaceCheck(telemetry.latitude(), telemetry.longitude(), effAlt, System.currentTimeMillis(), response));
                } else if (!response.safe()) {
                    airspaceCheckCache.remove(cacheKey);
                }
            }
            return response;
        } catch (Exception ex) {
            log.debug("Airspace compliance check failed for telemetry [lat={}, lon={}, alt={}]: {}",
                    telemetry.latitude(), telemetry.longitude(), effAlt, ex.getMessage());
            return null;
        }
    }

    private static String toAlertSeverity(ConflictSeverity severity) {
        if (severity == null) {
            return "HIGH";
        }
        return switch (severity) {
            case EMERGENCY, CRITICAL -> "CRITICAL";
            case HIGH -> "HIGH";
            case WARNING, MEDIUM -> "MEDIUM";
            case LOW -> "LOW";
        };
    }

    private void triggerAlert(
            String droneId,
            String flightId,
            String conflictId,
            String alertType,
            String severity,
            String message,
            Double breachValue,
            Double thresholdValue,
            String messageKey,
            Map<String, Object> messageParams) {
        try {
            String url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts";
            Map<String, Object> details = new LinkedHashMap<>();
            if (breachValue != null || thresholdValue != null) {
                details.put("breachValue", breachValue != null ? Math.round(breachValue * 100.0) / 100.0 : 0.0);
                details.put("thresholdValue", thresholdValue != null ? Math.round(thresholdValue * 100.0) / 100.0 : 0.0);
            }
            if (messageKey != null && !messageKey.isBlank()) {
                details.put("messageKey", messageKey);
                details.put("messageParams", messageParams != null ? new LinkedHashMap<>(messageParams) : Map.of());
            }
            AlertTriggerPostVm payload = new AlertTriggerPostVm(
                    alertType,
                    severity,
                    flightId,
                    droneId,
                    null,
                    conflictId,
                    null,
                    message,
                    details.isEmpty() ? null : details);
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Triggered operational alert [{}] for flight '{}' in alert service", alertType, flightId);
        } catch (Exception ex) {
            log.warn("Failed to trigger operational alert in alert service for flight '{}': {}", flightId,
                    ex.getMessage());
        }
    }

    private void autoResolveLinkedAlerts(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank()) {
            return;
        }
        try {
            String url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts/resolve-by-conflict/" + conflictId;
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("resolutionNotes", resolutionNotes))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not auto-resolve alerts for conflict '{}': {}", conflictId, ex.getMessage());
        }
    }

    @Override
    public void registerResolutionGraceWindow(String primaryFlightId, String secondaryFlightId, long durationSeconds) {
        if (primaryFlightId == null || primaryFlightId.isBlank()
                || secondaryFlightId == null || secondaryFlightId.isBlank()) {
            return;
        }
        Instant now = Instant.now();
        if (pairResolutionCooldownUntil.size() > 256) {
            pairResolutionCooldownUntil.entrySet().removeIf(entry -> now.isAfter(entry.getValue()));
        }
        long clampedSec = Math.max(10L, Math.min(300L, durationSeconds));
        pairResolutionCooldownUntil.put(
                canonicalPairKey(primaryFlightId, secondaryFlightId),
                now.plusSeconds(clampedSec));
    }

    private boolean isInResolutionGraceWindow(String flightA, String flightB) {
        if (flightA == null || flightB == null) {
            return false;
        }
        String key = canonicalPairKey(flightA, flightB);
        Instant until = pairResolutionCooldownUntil.get(key);
        if (until == null) {
            return false;
        }
        if (Instant.now().isAfter(until)) {
            pairResolutionCooldownUntil.remove(key, until);
            return false;
        }
        return true;
    }

    private static String canonicalPairKey(String flightA, String flightB) {
        String a = flightA.trim();
        String b = flightB.trim();
        return a.compareTo(b) <= 0 ? a + "::" + b : b + "::" + a;
    }

    private boolean isImmediateNmac(double distHoriz, double distVert) {
        return distHoriz < criticalHorizontalM && distVert < criticalVerticalM;
    }

    private boolean isImminentAcasRa(double distHoriz, double distVert, CpaResult cpa) {
        if (isImmediateNmac(distHoriz, distVert)) {
            return true;
        }
        return cpa != null
                && cpa.acasRaBreachPredicted()
                && distHoriz < acasRaMaxDistanceM;
    }

    private boolean isHorizontallyClearOfConflict(double distHoriz, CpaResult cpa, double sumHorizPaddingM) {
        double effHoriz = horizontalThresholdM + sumHorizPaddingM;
        return distHoriz > (effHoriz + 50.0)
                && (cpa == null || (!cpa.wellClearBreachPredicted()
                        && (cpa.horizTcpa() <= 0.0 || cpa.horizDcpa() >= effHoriz)));
    }

    private boolean isVerticallyClearOfConflict(double distVert, CpaResult cpa, double sumVertPaddingM) {
        double effVert = verticalThresholdM + sumVertPaddingM;
        return distVert >= (effVert + 10.0)
                && (cpa == null || (!cpa.wellClearBreachPredicted()
                        && (cpa.tcpa() <= 0.0 || cpa.projectedVertDist() >= effVert)));
    }

    private double computeSumHorizontalPadding(TelemetryBriefVm t1, TelemetryBriefVm t2) {
        Double h1Raw = t1 != null ? t1.effectiveHorizontalAccuracyM() : null;
        Double h2Raw = t2 != null ? t2.effectiveHorizontalAccuracyM() : null;
        double h1 = h1Raw != null && h1Raw > 0.0 ? h1Raw : 0.0;
        double h2 = h2Raw != null && h2Raw > 0.0 ? h2Raw : 0.0;
        if (h1 <= 0.0 && h2 <= 0.0) {
            return 0.0;
        }
        return Math.round(Math.min(60.0, sumHorizZScore * Math.hypot(h1, h2)) * 100.0) / 100.0;
    }

    private double computeSumVerticalPadding(TelemetryBriefVm t1, TelemetryBriefVm t2) {
        Double v1Raw = t1 != null ? t1.effectiveVerticalAccuracyM() : null;
        Double v2Raw = t2 != null ? t2.effectiveVerticalAccuracyM() : null;
        double v1 = v1Raw != null && v1Raw > 0.0 ? v1Raw : 0.0;
        double v2 = v2Raw != null && v2Raw > 0.0 ? v2Raw : 0.0;
        if (v1 <= 0.0 && v2 <= 0.0) {
            return 0.0;
        }
        return Math.round(Math.min(20.0, sumVertZScore * Math.hypot(v1, v2)) * 100.0) / 100.0;
    }

    private int recordPersistenceSample(
            String pairKey,
            String flight1Id,
            TelemetryBriefVm tel1,
            String flight2Id,
            TelemetryBriefVm tel2,
            String triggerFlightId,
            boolean hit) {
        if (pairKey == null || (!hit && !pairPersistenceWindows.containsKey(pairKey))) {
            return hit ? 1 : 0;
        }
        boolean f1CanonicalFirst = flight1Id != null && (flight2Id == null || flight1Id.compareTo(flight2Id) <= 0);
        TelemetryBriefVm telA = f1CanonicalFirst ? tel1 : tel2;
        TelemetryBriefVm telB = f1CanonicalFirst ? tel2 : tel1;
        Instant tsA = telA != null && telA.timestamp() != null ? telA.timestamp().toInstant() : null;
        Instant tsB = telB != null && telB.timestamp() != null ? telB.timestamp().toInstant() : null;
        Instant now = Instant.now();
        Instant sampleEpoch = resolveSampleEpoch(tsA, tsB, now);

        int windowN = Math.max(1, daaPersistenceN);
        Instant sampleCutoff = sampleEpoch.minusMillis((long) (Math.max(daaPersistenceTimeSec * 2.0, 15.0) * 1000.0));
        PairPersistenceState state = pairPersistenceWindows.computeIfAbsent(pairKey, k -> new PairPersistenceState());
        synchronized (state) {
            while (!state.samples.isEmpty() && state.samples.peekFirst().sampleEpoch().isBefore(sampleCutoff)) {
                state.samples.removeFirst();
            }

            boolean shouldCommit;
            if (state.samples.isEmpty()) {
                shouldCommit = true;
            } else if (tsA != null || tsB != null) {
                boolean aAdvanced = tsA != null && !tsA.equals(state.lastSampleTsA);
                boolean bAdvanced = tsB != null && !tsB.equals(state.lastSampleTsB);
                boolean bothAdvanced = aAdvanced && bAdvanced;
                long epochStepMs = state.lastSampleEpoch != null
                        ? Math.abs(Duration.between(state.lastSampleEpoch, sampleEpoch).toMillis())
                        : MIN_PERSISTENCE_EPOCH_STEP_MS;
                shouldCommit = bothAdvanced
                        || ((aAdvanced || bAdvanced) && epochStepMs >= MIN_PERSISTENCE_EPOCH_STEP_MS);
            } else {
                long wallStepMs = state.lastWallUpdatedAt != null
                        ? Duration.between(state.lastWallUpdatedAt, now).toMillis()
                        : MIN_PERSISTENCE_EPOCH_STEP_MS;
                boolean oppositeFlightPingPong = triggerFlightId != null
                        && state.lastTriggerFlightId != null
                        && !triggerFlightId.equals(state.lastTriggerFlightId);
                shouldCommit = !oppositeFlightPingPong || wallStepMs >= MIN_PERSISTENCE_EPOCH_STEP_MS;
            }

            if (shouldCommit) {
                state.samples.addLast(new PersistenceSample(sampleEpoch, now, hit));
                while (state.samples.size() > windowN) {
                    state.samples.removeFirst();
                }
                state.lastSampleTsA = tsA;
                state.lastSampleTsB = tsB;
                state.lastTriggerFlightId = triggerFlightId;
                state.lastSampleEpoch = sampleEpoch;
                state.lastWallUpdatedAt = now;
            } else if (hit && !state.samples.peekLast().hit()) {
                state.samples.removeLast();
                state.samples.addLast(new PersistenceSample(sampleEpoch, now, true));
                state.lastWallUpdatedAt = now;
            }

            int hits = 0;
            for (PersistenceSample sample : state.samples) {
                if (sample.hit()) {
                    hits++;
                }
            }
            return hits;
        }
    }

    private static Instant resolveSampleEpoch(Instant tsA, Instant tsB, Instant fallbackNow) {
        if (tsA != null && tsB != null) {
            return tsA.isAfter(tsB) ? tsA : tsB;
        }
        if (tsA != null) {
            return tsA;
        }
        if (tsB != null) {
            return tsB;
        }
        return fallbackNow;
    }

    private boolean isPersistenceQualifiedForCreation(
            String pairKey,
            int persistenceHits,
            boolean isSeparationLoss,
            boolean immediateNmac,
            boolean imminentAcasRa,
            CpaResult cpa) {
        double urgencySec = cpa == null
                ? 0.0
                : (cpa.wellClearBreachPredicted()
                        ? Math.min(cpa.tcpa(), cpa.wellClearEntrySec())
                        : cpa.tcpa());
        if (immediateNmac || imminentAcasRa || isSeparationLoss || urgencySec <= 45.0) {
            return true;
        }
        if (persistenceHits >= Math.max(1, daaPersistenceM)) {
            return true;
        }
        PairPersistenceState state = pairPersistenceWindows.get(pairKey);
        if (state == null) {
            return false;
        }
        synchronized (state) {
            Instant firstHit = null;
            Instant lastHit = null;
            for (PersistenceSample sample : state.samples) {
                if (sample.hit()) {
                    if (firstHit == null) {
                        firstHit = sample.sampleEpoch();
                    }
                    lastHit = sample.sampleEpoch();
                }
            }
            if (firstHit != null && lastHit != null) {
                double spanSec = Math.abs(Duration.between(firstHit, lastHit).toMillis()) / 1000.0;
                return spanSec >= daaPersistenceTimeSec;
            }
        }
        return false;
    }

    private boolean isWithinHysteresisHold(Conflict conflict) {
        if (conflict == null || daaHysteresisTimeSec <= 0.0) {
            return false;
        }
        Instant now = Instant.now();
        long holdMillis = (long) (daaHysteresisTimeSec * 1000.0);
        if (conflict.getDetectedAt() != null
                && conflict.getDetectedAt().toInstant().plusMillis(holdMillis).isAfter(now)) {
            return true;
        }
        if (conflict.getPrimaryFlightId() != null && conflict.getSecondaryFlightId() != null) {
            Instant lastActive = pairLastConflictAt.get(
                    canonicalPairKey(conflict.getPrimaryFlightId(), conflict.getSecondaryFlightId()));
            if (lastActive != null && lastActive.plusMillis(holdMillis).isAfter(now)) {
                return true;
            }
        }
        return false;
    }

    private void pruneStalePairMaps(Set<String> activeFlightIds) {
        Instant now = Instant.now();
        long nowMs = System.currentTimeMillis();
        pairResolutionCooldownUntil.entrySet().removeIf(entry -> now.isAfter(entry.getValue()));
        Instant sampleCutoff = now.minusMillis((long) (Math.max(daaPersistenceTimeSec * 2.0, 15.0) * 1000.0));
        pairPersistenceWindows.entrySet().removeIf(entry -> {
            if (isPairKeyActive(entry.getKey(), activeFlightIds)) return false;
            PairPersistenceState st = entry.getValue();
            if (st == null) return true;
            synchronized (st) {
                return st.samples.isEmpty()
                        || st.lastWallUpdatedAt == null
                        || st.lastWallUpdatedAt.isBefore(sampleCutoff);
            }
        });
        Instant lastCutoff = now.minusMillis((long) (Math.max(daaHysteresisTimeSec * 4.0, 60.0) * 1000.0));
        pairLastConflictAt.entrySet().removeIf(
                entry -> !isPairKeyActive(entry.getKey(), activeFlightIds) && entry.getValue().isBefore(lastCutoff));
        airspaceCheckCache.entrySet().removeIf(entry -> (nowMs - entry.getValue().checkedAtMs()) >= AIRSPACE_CACHE_TTL_MS);
        lastSnapshotByConflict.entrySet().removeIf(entry -> (nowMs - entry.getValue().recordedAtMs()) >= SNAPSHOT_CACHE_TTL_MS);
        Instant telemetryCutoff = now.minusSeconds(TELEMETRY_CACHE_TTL_SECONDS);
        List<String> expiredTelemetryKeys = new ArrayList<>();
        for (Map.Entry<String, CachedTelemetry> entry : latestTelemetryCache.entrySet()) {
            if (entry.getValue() == null || entry.getValue().cachedAt().isBefore(telemetryCutoff)) {
                expiredTelemetryKeys.add(entry.getKey());
            }
        }
        for (String expiredKey : expiredTelemetryKeys) {
            latestTelemetryCache.remove(expiredKey);
            removeFlightFromSpatialGrid(expiredKey);
        }
        for (String gridFlightId : new ArrayList<>(flightSpatialCell.keySet())) {
            if (!latestTelemetryCache.containsKey(gridFlightId)) {
                removeFlightFromSpatialGrid(gridFlightId);
            }
        }
        if (pairPersistenceWindows.size() > 512) pairPersistenceWindows.clear();
        if (pairLastConflictAt.size() > 512) pairLastConflictAt.clear();
        if (airspaceCheckCache.size() > MAX_AIRSPACE_CACHE_ENTRIES) airspaceCheckCache.clear();
        if (lastSnapshotByConflict.size() > MAX_SNAPSHOT_CACHE_ENTRIES) lastSnapshotByConflict.clear();
    }

    private static boolean isPairKeyActive(String pairKey, Set<String> activeFlightIds) {
        if (pairKey == null || activeFlightIds == null || activeFlightIds.isEmpty()) {
            return false;
        }
        int sep = pairKey.indexOf("::");
        if (sep <= 0) {
            return false;
        }
        String a = pairKey.substring(0, sep);
        String b = pairKey.substring(sep + 2);
        return activeFlightIds.contains(a) && activeFlightIds.contains(b);
    }

    private void applySeraAndDaaMetadata(
            Conflict target,
            SeraRightOfWayEvaluator.Decision sera,
            double sumHorizPaddingM,
            double sumVertPaddingM,
            int persistenceHits) {
        if (target == null) {
            return;
        }
        if (sera != null) {
            target.setEncounterGeometry(sera.encounterGeometry());
            target.setGiveWayFlightId(sera.giveWayFlightId());
            target.setRightOfWayRule(sera.rightOfWayRule());
        }
        target.setSumHorizontalPaddingM(sumHorizPaddingM > 0.0 ? sumHorizPaddingM : null);
        target.setSumVerticalPaddingM(sumVertPaddingM > 0.0 ? sumVertPaddingM : null);
        target.setDaaPersistenceCount(persistenceHits);
    }

    private String primaryDroneIdFallback(TelemetryBriefVm tel) {
        return tel != null ? tel.droneId() : null;
    }

    private boolean isGroundOrTerminalPadPhase(TelemetryBriefVm telemetry) {
        if (telemetry == null) {
            return true;
        }
        Double alt = telemetry.effectiveAltitudeM();
        if (alt != null && alt <= 5.0) {
            return true;
        }
        String mode = telemetry.flightMode() != null
                ? telemetry.flightMode().trim().toUpperCase(Locale.ROOT)
                : "";
        if ("LANDED".equals(mode) || "EMERGENCY_STOP".equals(mode) || "IDLE".equals(mode)) {
            return true;
        }
        return ("TAKEOFF".equals(mode) || "LANDING".equals(mode)) && alt != null && alt <= 20.0;
    }

    private void autoResolvePairConflictsLive(
            String flightAId,
            String flightBId,
            List<FlightBriefVm> activeFlights,
            String reason,
            boolean allowResolveAcas) {
        LiveAutoResolveResult outcome = runInTransactionResult(() -> {
            List<Conflict> activeConflicts = conflictRepository.findActiveBetweenFlights(
                    flightAId, flightBId, ACTIVE_STATUSES);
            List<ResolvedConflictContext> contexts = new ArrayList<>();
            Set<String> resolvedIds = new HashSet<>();
            for (Conflict existing : activeConflicts) {
                if (!allowResolveAcas && isAlreadyAcasResolving(existing)) {
                    continue;
                }
                if (isWithinHysteresisHold(existing)) {
                    continue;
                }
                contexts.add(toResolvedContext(existing));
                if (existing.getId() != null) {
                    resolvedIds.add(existing.getId());
                }
                conflictDetectionMapper.resolveConflictAuto(existing, "SYSTEM_AUTO");
                conflictRepository.save(existing);
                log.info("LIVE CONFLICT AUTO-RESOLVED: Conflict {} ({})", existing.getId(), reason);
            }
            if (contexts.isEmpty()) {
                return new LiveAutoResolveResult(contexts, false, false);
            }
            boolean flightACleared = !hasRemainingActivePairConflicts(flightAId, resolvedIds);
            boolean flightBCleared = !hasRemainingActivePairConflicts(flightBId, resolvedIds);
            return new LiveAutoResolveResult(contexts, flightACleared, flightBCleared);
        });
        if (outcome != null) {
            if (outcome.flightACleared() && flightAId != null) {
                flightsWithActivePairConflicts.remove(flightAId);
            }
            if (outcome.flightBCleared() && flightBId != null) {
                flightsWithActivePairConflicts.remove(flightBId);
            }
            if (outcome.contexts() != null) {
                for (ResolvedConflictContext ctx : outcome.contexts()) {
                    if (ctx.conflictId() != null) lastSnapshotByConflict.remove(ctx.conflictId());
                    handlePostClearOfConflict(ctx, activeFlights, reason);
                }
            }
        }
    }

    private boolean hasRemainingActivePairConflicts(String flightId, Set<String> justResolvedIds) {
        if (flightId == null || flightId.isBlank()) {
            return false;
        }
        List<Conflict> remaining = conflictRepository.findActivePairConflictsForFlight(flightId, ACTIVE_STATUSES);
        if (remaining == null || remaining.isEmpty()) {
            return false;
        }
        for (Conflict conflict : remaining) {
            if (conflict != null && (conflict.getId() == null || !justResolvedIds.contains(conflict.getId()))) {
                return true;
            }
        }
        return false;
    }

    private int resolveScanPairConflicts(
            List<Conflict> activeConflicts,
            List<FlightBriefVm> activeFlights,
            String reason,
            double distHoriz,
            double distVert) {
        List<ResolvedConflictContext> contexts = runInTransactionResult(() -> {
            List<ResolvedConflictContext> list = new ArrayList<>();
            for (Conflict existing : activeConflicts) {
                list.add(toResolvedContext(existing));
                conflictDetectionMapper.resolveConflictAuto(existing, "SYSTEM_AUTO");
                conflictRepository.save(existing);
            }
            return list;
        });
        int resolvedCount = 0;
        if (contexts != null) {
            for (int idx = 0; idx < contexts.size(); idx++) {
                ResolvedConflictContext ctx = contexts.get(idx);
                Conflict existing = activeConflicts.get(idx);
                if (ctx.conflictId() != null) lastSnapshotByConflict.remove(ctx.conflictId());
                resolvedCount++;
                handlePostClearOfConflict(ctx, activeFlights, reason);
                if (distHoriz >= 0.0 && distVert >= 0.0) {
                    log.info(
                            "CONFLICT AUTO-RESOLVED: Conflict {} cleared safe separation buffer (dist: {}m, vert: {}m)",
                            existing.getId(), Math.round(distHoriz), Math.round(distVert));
                } else {
                    log.info("CONFLICT AUTO-RESOLVED: Conflict {} ({})", existing.getId(), reason);
                }
            }
        }
        return resolvedCount;
    }

    private boolean isAlreadyAcasResolving(Conflict conflict) {
        if (conflict == null) {
            return false;
        }
        if (conflict.getStatus() == ConflictStatus.RESOLVING) {
            return true;
        }
        Map<String, Object> actions = conflict.getResolutionActions();
        return actions != null && "ACAS_COORDINATED_VERTICAL".equals(actions.get("mode"));
    }

    private boolean isNmacAlreadyDelegated(Conflict conflict) {
        if (conflict == null || conflict.getData() == null) {
            return false;
        }
        Object val = conflict.getData().get("nmacDelegated");
        return Boolean.TRUE.equals(val) || "true".equalsIgnoreCase(String.valueOf(val));
    }

    private void markNmacDelegated(Conflict conflict) {
        if (conflict == null) {
            return;
        }
        Map<String, Object> dataCopy = conflict.getData() != null
                ? new LinkedHashMap<>(conflict.getData())
                : new LinkedHashMap<>();
        dataCopy.put("nmacDelegated", true);
        conflict.setData(dataCopy);
    }

    private void attachMessageMetadata(Conflict conflict, String messageKey, Map<String, Object> messageParams) {
        if (conflict == null || messageKey == null || messageKey.isBlank()) {
            return;
        }
        Map<String, Object> dataCopy = conflict.getData() != null
                ? new LinkedHashMap<>(conflict.getData())
                : new LinkedHashMap<>();
        dataCopy.put("messageKey", messageKey);
        dataCopy.put("messageParams", messageParams != null ? new LinkedHashMap<>(messageParams) : Map.of());
        conflict.setData(dataCopy);
    }

    private void attachPairConflictMessageMetadata(
            Conflict conflict,
            String primaryLabel,
            String secondaryLabel,
            Double distHoriz,
            Double distVert,
            Integer timeToConflict) {
        boolean predicted = distHoriz != null && distHoriz >= 150.0;
        String pLabel = primaryLabel != null && !primaryLabel.isBlank() ? primaryLabel : "unknown";
        String sLabel = secondaryLabel != null && !secondaryLabel.isBlank() ? secondaryLabel : "unknown";
        if (predicted) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("primaryFlight", pLabel);
            params.put("secondaryFlight", sLabel);
            params.put("horizM", Math.round(distHoriz * 10.0) / 10.0);
            params.put("tcpaSec", timeToConflict != null ? timeToConflict : 0);
            attachMessageMetadata(conflict, "CONFLICT_PREDICTED_CONVERGENCE", params);
        } else {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("primaryFlight", pLabel);
            params.put("secondaryFlight", sLabel);
            params.put("horizM", distHoriz != null ? Math.round(distHoriz * 10.0) / 10.0 : 0.0);
            params.put("vertM", distVert != null ? Math.round(distVert * 10.0) / 10.0 : 0.0);
            attachMessageMetadata(conflict, "CONFLICT_LOSS_OF_SEPARATION", params);
        }
    }

    private Map<String, Object> buildPairAlertParams(
            boolean isSeparationLoss,
            String otherFlightLabel,
            double distHoriz,
            CpaResult cpa) {
        if (isSeparationLoss) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("flight", otherFlightLabel != null && !otherFlightLabel.isBlank() ? otherFlightLabel : "unknown");
            params.put("horizM", Math.round(distHoriz * 10.0) / 10.0);
            return params;
        }
        double dcpa = cpa != null ? cpa.dcpa() : distHoriz;
        double vertCpa = cpa != null ? cpa.projectedVertDist() : 0.0;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("horizM", Math.round(dcpa * 10.0) / 10.0);
        params.put("minHorizM", Math.round(horizontalThresholdM));
        params.put("vertM", Math.round(vertCpa * 10.0) / 10.0);
        return params;
    }

    private String buildPairAlertMessage(
            boolean isSeparationLoss,
            String otherFlightLabel,
            double distHoriz,
            CpaResult cpa) {
        if (isSeparationLoss) {
            return String.format(Locale.US, "Loss of separation with flight %s (%.1fm)", otherFlightLabel, distHoriz);
        }
        double dcpa = cpa != null ? cpa.dcpa() : distHoriz;
        double vertCpa = cpa != null ? cpa.projectedVertDist() : 0.0;
        return String.format(Locale.US,
                "Predicted separation loss: %.1fm horizontal (min %.0fm), %.1fm vertical",
                dcpa, horizontalThresholdM, vertCpa);
    }

    private AcasVerticalPlan computeCoordinatedVerticalPlan(
            String flightAId,
            String flightALabel,
            String droneAId,
            double altA,
            String flightBId,
            String flightBLabel,
            String droneBId,
            double altB,
            SeraRightOfWayEvaluator.Decision sera,
            CpaResult cpa) {
        boolean singleSidedYield = sera != null && sera.giveWayFlightId() != null
                && ("SERA_3210_MANNED_PRIORITY".equals(sera.rightOfWayRule())
                        || "SERA_3210_SPECIAL_OPS".equals(sera.rightOfWayRule())
                        || "SERA_3210_PRIORITY".equals(sera.rightOfWayRule()));
        if (singleSidedYield) {
            boolean aYields = sera.giveWayFlightId().equals(flightAId);
            String yieldFlightId = aYields ? flightAId : flightBId;
            String yieldLabel = aYields ? flightALabel : flightBLabel;
            String yieldDroneId = aYields ? droneAId : droneBId;
            double yieldAlt = aYields ? altA : altB;
            String keeperLabel = aYields ? flightBLabel : flightALabel;
            double keeperAlt = aYields ? altB : altA;

            double effectiveTcpa = cpa == null
                    ? 0.0
                    : (cpa.acasRaBreachPredicted()
                            ? Math.min(cpa.tcpa(), cpa.acasRaEntrySec())
                            : cpa.tcpa());
            boolean imminentNonCrossingGuard = effectiveTcpa < ACAS_NON_CROSSING_TCPA_SEC;

            boolean climb = yieldAlt >= keeperAlt;
            double targetAlt = climb
                    ? Math.min(145.0, Math.max(Math.round(yieldAlt + 35.0), Math.round(keeperAlt + 45.0)))
                    : Math.max(35.0, Math.min(Math.round(yieldAlt - 35.0), Math.round(keeperAlt - 45.0)));
            double nonCrossingSep = Math.abs(targetAlt - keeperAlt);
            boolean blockCrossingDescent = imminentNonCrossingGuard
                    && yieldAlt > keeperAlt
                    && nonCrossingSep >= criticalVerticalM;
            boolean blockCrossingClimb = imminentNonCrossingGuard
                    && yieldAlt < keeperAlt
                    && nonCrossingSep >= criticalVerticalM;
            if (climb && nonCrossingSep < 40.0 && keeperAlt - 45.0 >= 35.0 && !blockCrossingDescent) {
                climb = false;
                targetAlt = Math.max(35.0, Math.round(keeperAlt - 45.0));
            } else if (!climb && nonCrossingSep < 40.0 && keeperAlt + 45.0 <= 145.0 && !blockCrossingClimb) {
                climb = true;
                targetAlt = Math.min(145.0, Math.round(keeperAlt + 45.0));
            }

            String actionVerb = climb ? "climbing" : "descending";
            String summary = String.format(Locale.US,
                    "ACAS RA active (SERA priority): %s %s to %.0fm (yielding right-of-way to %s)",
                    yieldLabel, actionVerb, targetAlt, keeperLabel);

            Map<String, Object> actions = new LinkedHashMap<>();
            actions.put("mode", "ACAS_COORDINATED_VERTICAL");
            if (climb) {
                actions.put("climberFlightId", yieldFlightId);
                if (yieldDroneId != null && !yieldDroneId.isBlank()) {
                    actions.put("climberDroneId", yieldDroneId);
                }
                actions.put("climberTargetAltM", targetAlt);
            } else {
                actions.put("descenderFlightId", yieldFlightId);
                if (yieldDroneId != null && !yieldDroneId.isBlank()) {
                    actions.put("descenderDroneId", yieldDroneId);
                }
                actions.put("descenderTargetAltM", targetAlt);
            }
            actions.put("rightOfWayRule", sera.rightOfWayRule());
            actions.put("summary", summary);

            return climb
                    ? new AcasVerticalPlan(yieldFlightId, yieldDroneId, targetAlt, null, null, 0.0, actions)
                    : new AcasVerticalPlan(null, null, 0.0, yieldFlightId, yieldDroneId, targetAlt, actions);
        }

        boolean aClimbs = Math.abs(altA - altB) >= 3.0
                ? altA > altB
                : flightAId.compareTo(flightBId) < 0;

        String climberFlightId = aClimbs ? flightAId : flightBId;
        String climberLabel = aClimbs ? flightALabel : flightBLabel;
        String climberDroneId = aClimbs ? droneAId : droneBId;
        double climberBaseAlt = aClimbs ? altA : altB;

        String descenderFlightId = aClimbs ? flightBId : flightAId;
        String descenderLabel = aClimbs ? flightBLabel : flightALabel;
        String descenderDroneId = aClimbs ? droneBId : droneAId;
        double descenderBaseAlt = aClimbs ? altB : altA;

        double descenderTarget = Math.max(35.0, Math.round(descenderBaseAlt - 30.0));
        double climberTarget = Math.min(145.0, Math.max(Math.round(climberBaseAlt + 30.0), descenderTarget + 45.0));
        if (climberTarget - descenderTarget < 40.0 && descenderTarget > 35.0) {
            descenderTarget = Math.max(35.0, climberTarget - 45.0);
        }

        String summary = String.format(Locale.US,
                "ACAS RA active: %s climbing to %.0fm, %s descending to %.0fm",
                climberLabel, climberTarget, descenderLabel, descenderTarget);

        Map<String, Object> actions = new LinkedHashMap<>();
        actions.put("mode", "ACAS_COORDINATED_VERTICAL");
        actions.put("climberFlightId", climberFlightId);
        if (climberDroneId != null && !climberDroneId.isBlank()) {
            actions.put("climberDroneId", climberDroneId);
        }
        actions.put("climberTargetAltM", climberTarget);
        actions.put("descenderFlightId", descenderFlightId);
        if (descenderDroneId != null && !descenderDroneId.isBlank()) {
            actions.put("descenderDroneId", descenderDroneId);
        }
        actions.put("descenderTargetAltM", descenderTarget);
        actions.put("summary", summary);

        return new AcasVerticalPlan(
                climberFlightId, climberDroneId, climberTarget,
                descenderFlightId, descenderDroneId, descenderTarget,
                actions);
    }

    private void dispatchAcasAvoidanceCommands(String conflictId, AcasVerticalPlan plan) {
        if (plan.climberFlightId() != null && plan.climberDroneId() != null && !plan.climberDroneId().isBlank()) {
            String climbParams = String.format(Locale.US,
                    "{\"targetAltitude\":%.1f,\"targetAltitudeM\":%.1f,\"conflictId\":\"%s\",\"source\":\"ACAS_RA\",\"maneuver\":\"CLIMB\"}",
                    plan.climberTargetAlt(), plan.climberTargetAlt(), conflictId);
            dispatchDroneCommand(plan.climberDroneId(), plan.climberFlightId(), "SET_ALTITUDE", 0, climbParams);
        }
        if (plan.descenderFlightId() != null && plan.descenderDroneId() != null && !plan.descenderDroneId().isBlank()) {
            String descendParams = String.format(Locale.US,
                    "{\"targetAltitude\":%.1f,\"targetAltitudeM\":%.1f,\"conflictId\":\"%s\",\"source\":\"ACAS_RA\",\"maneuver\":\"DESCEND\"}",
                    plan.descenderTargetAlt(), plan.descenderTargetAlt(), conflictId);
            dispatchDroneCommand(plan.descenderDroneId(), plan.descenderFlightId(), "SET_ALTITUDE", 0, descendParams);
        }
    }

    private void dispatchDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            String parametersJson) {
        if (droneId == null || droneId.isBlank() || flightId == null || flightId.isBlank()) {
            return;
        }
        String droneUrl = serviceUrlConfig != null ? serviceUrlConfig.getDroneUrl() : null;
        if (droneUrl == null || droneUrl.isBlank()) {
            return;
        }
        try {
            String url = droneUrl + "/api/v1/drones/" + droneId.trim() + "/commands";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "commandType", commandType,
                            "flightId", flightId.trim(),
                            "priority", priority,
                            "parameters", parametersJson != null ? parametersJson : "{}"))
                    .retrieve()
                    .toBodilessEntity();
            log.info("Dispatched ACAS C2 command {} (priority={}) to drone {} for flight {}",
                    commandType, priority, droneId, flightId);
        } catch (Exception ex) {
            log.warn("Failed to dispatch ACAS C2 command {} to drone {} (flight {}): {}",
                    commandType, droneId, flightId, ex.getMessage());
        }
    }

    private ResolvedConflictContext toResolvedContext(Conflict conflict) {
        if (conflict == null) {
            return new ResolvedConflictContext(null, null, null, false, Map.of());
        }
        Map<String, Object> actionsCopy = conflict.getResolutionActions() != null
                ? new LinkedHashMap<>(conflict.getResolutionActions())
                : Map.of();
        return new ResolvedConflictContext(
                conflict.getId(),
                conflict.getPrimaryFlightId(),
                conflict.getSecondaryFlightId(),
                isAlreadyAcasResolving(conflict),
                actionsCopy);
    }

    private void handlePostClearOfConflict(
            ResolvedConflictContext ctx,
            List<FlightBriefVm> activeFlights,
            String resolutionNotes) {
        if (ctx == null || ctx.conflictId() == null) {
            return;
        }
        if (ctx.wasAcasResolving()) {
            Map<String, String> activeDroneByFlight = new LinkedHashMap<>();
            Map<String, String> activeStatusByFlight = new LinkedHashMap<>();
            if (activeFlights != null) {
                for (FlightBriefVm f : activeFlights) {
                    if (f != null && f.id() != null) {
                        if (f.droneId() != null && !f.droneId().isBlank()) {
                            activeDroneByFlight.put(f.id(), f.droneId());
                        }
                        if (f.status() != null && !f.status().isBlank()) {
                            activeStatusByFlight.put(f.id(), f.status().trim());
                        }
                    }
                }
            }
            String resumeParams = String.format(Locale.US,
                    "{\"conflictId\":\"%s\",\"reason\":\"CLEAR_OF_CONFLICT\"}", ctx.conflictId());
            String climberFlight = asNonBlankString(ctx.resolutionActions().get("climberFlightId"));
            String climberDrone = asNonBlankString(ctx.resolutionActions().get("climberDroneId"));
            String descenderFlight = asNonBlankString(ctx.resolutionActions().get("descenderFlightId"));
            String descenderDrone = asNonBlankString(ctx.resolutionActions().get("descenderDroneId"));

            if (climberFlight != null && activeDroneByFlight.containsKey(climberFlight)
                    && isResumeAllowedForFlightStatus(activeStatusByFlight.get(climberFlight))) {
                dispatchDroneCommand(
                        climberDrone != null ? climberDrone : activeDroneByFlight.get(climberFlight),
                        climberFlight, "RESUME", 1, resumeParams);
            }
            if (descenderFlight != null && activeDroneByFlight.containsKey(descenderFlight)
                    && isResumeAllowedForFlightStatus(activeStatusByFlight.get(descenderFlight))) {
                dispatchDroneCommand(
                        descenderDrone != null ? descenderDrone : activeDroneByFlight.get(descenderFlight),
                        descenderFlight, "RESUME", 1, resumeParams);
            }
            if (climberFlight == null && descenderFlight == null) {
                if (ctx.primaryFlightId() != null && activeDroneByFlight.containsKey(ctx.primaryFlightId())
                        && isResumeAllowedForFlightStatus(activeStatusByFlight.get(ctx.primaryFlightId()))) {
                    dispatchDroneCommand(activeDroneByFlight.get(ctx.primaryFlightId()),
                            ctx.primaryFlightId(), "RESUME", 1, resumeParams);
                }
                if (ctx.secondaryFlightId() != null && activeDroneByFlight.containsKey(ctx.secondaryFlightId())
                        && isResumeAllowedForFlightStatus(activeStatusByFlight.get(ctx.secondaryFlightId()))) {
                    dispatchDroneCommand(activeDroneByFlight.get(ctx.secondaryFlightId()),
                            ctx.secondaryFlightId(), "RESUME", 1, resumeParams);
                }
            }
        }
        autoResolveLinkedAlerts(ctx.conflictId(), resolutionNotes);
        autoResolveLinkedEmergencyIncidents(ctx.conflictId(), resolutionNotes);
    }

    private static boolean isResumeAllowedForFlightStatus(String status) {
        if (status == null || status.isBlank()) {
            return true;
        }
        return !"diverted".equalsIgnoreCase(status) && !"emergency_landing".equalsIgnoreCase(status);
    }

    private static String asNonBlankString(Object val) {
        if (val instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        return null;
    }

    private void autoResolveLinkedEmergencyIncidents(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank() || serviceUrlConfig == null) {
            return;
        }
        String emergencyUrl = serviceUrlConfig.getEmergencyUrl();
        if (emergencyUrl == null || emergencyUrl.isBlank()) {
            return;
        }
        try {
            String url = emergencyUrl + "/api/v1/emergency/incidents/resolve-by-conflict/" + conflictId.trim();
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("resolutionNotes", resolutionNotes))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not auto-resolve linked emergency incidents for conflict '{}': {}",
                    conflictId, ex.getMessage());
        }
    }

    private void triggerPairNmacAudit(
            String droneAId, String flightAId, String flightALabel,
            String droneBId, String flightBId, String flightBLabel,
            String conflictId,
            AcasVerticalPlan acasPlan,
            double latA, double lonA, double altA,
            double latB, double lonB, double altB,
            double distHoriz,
            double distVert) {
        String actionA = acasPlan != null && flightAId != null && flightAId.equals(acasPlan.climberFlightId())
                ? "CLIMB"
                : "DESCEND";
        String actionB = "CLIMB".equals(actionA) ? "DESCEND" : "CLIMB";
        triggerEmergencyCollision(
                droneAId, flightAId, flightBLabel, conflictId, actionA, latA, lonA, altA, distHoriz, distVert);
        triggerEmergencyCollision(
                droneBId, flightBId, flightALabel, conflictId, actionB, latB, lonB, altB, distHoriz, distVert);
    }

    private void triggerEmergencyCollision(
            String droneId,
            String flightId,
            String otherFlightNumber,
            String conflictId,
            String executedAction,
            double midLat,
            double midLon,
            double midAlt,
            double distHoriz,
            double distVert) {
        String emergencyUrl = serviceUrlConfig.getEmergencyUrl();
        if (emergencyUrl == null || emergencyUrl.isBlank() || droneId == null || droneId.isBlank()) {
            return;
        }
        try {
            String url = emergencyUrl + "/api/v1/emergency/incidents";
            Map<String, Object> detectionData = new LinkedHashMap<>();
            detectionData.put("horizontalDistanceM", Math.round(distHoriz * 10.0) / 10.0);
            detectionData.put("verticalDistanceM", Math.round(distVert * 10.0) / 10.0);
            detectionData.put("otherFlightNumber", otherFlightNumber != null ? otherFlightNumber : "");
            detectionData.put("delegatedFromConflict", true);
            if (conflictId != null && !conflictId.isBlank()) {
                detectionData.put("conflictId", conflictId);
            }
            detectionData.put("executedAction", executedAction != null ? executedAction : "CLIMB");
            Map<String, Object> emergencyMsgParams = new LinkedHashMap<>();
            emergencyMsgParams.put("otherFlight", otherFlightNumber != null ? otherFlightNumber : "unknown");
            emergencyMsgParams.put("horizM", Math.round(distHoriz * 10.0) / 10.0);
            emergencyMsgParams.put("vertM", Math.round(distVert * 10.0) / 10.0);
            detectionData.put("messageKey", "EMERGENCY_NMAC_SEPARATION_LOSS");
            detectionData.put("messageParams", emergencyMsgParams);

            EmergencyReportPostVm payload = new EmergencyReportPostVm(
                    droneId,
                    flightId,
                    "collision_aircraft",
                    "critical",
                    String.format(Locale.US,
                            "CRITICAL mid-air separation loss with flight %s (horiz=%.1fm, vert=%.1fm)",
                            otherFlightNumber != null ? otherFlightNumber : "unknown", distHoriz, distVert),
                    detectionData,
                    midLat,
                    midLon,
                    midAlt);
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.warn("Recorded NMAC blackbox incident for conflict '{}' (flight '{}', drone '{}', action={})",
                    conflictId, flightId, droneId, executedAction);
        } catch (Exception ex) {
            log.warn("Failed to escalate collision emergency for flight '{}': {}", flightId, ex.getMessage());
        }
    }

    private ConflictSeverity determineSeverity(double distHoriz, double distVert) {
        if (distHoriz < criticalHorizontalM && distVert < criticalVerticalM) {
            return ConflictSeverity.CRITICAL;
        } else if (distHoriz < (criticalHorizontalM + 50.0) && distVert < (criticalVerticalM + 10.0)) {
            return ConflictSeverity.HIGH;
        } else if (distHoriz < horizontalThresholdM && distVert < verticalThresholdM) {
            return ConflictSeverity.MEDIUM;
        }
        return ConflictSeverity.LOW;
    }

    private ConflictSeverity determinePairSeverity(
            double distHoriz, double distVert, boolean isPredictedLoss, CpaResult cpa) {
        if (isImminentAcasRa(distHoriz, distVert, cpa)) {
            return ConflictSeverity.CRITICAL;
        }
        ConflictSeverity instant = determineSeverity(distHoriz, distVert);
        if (!isPredictedLoss || cpa == null) {
            return instant;
        }
        ConflictSeverity predicted = (cpa.dcpa() < (criticalHorizontalM + 50.0)
                && cpa.projectedVertDist() < (criticalVerticalM + 10.0)
                && cpa.tcpa() <= 45.0)
                        ? ConflictSeverity.HIGH
                        : ConflictSeverity.MEDIUM;
        return instant.ordinal() <= predicted.ordinal() ? instant : predicted;
    }

    private boolean isAlertableSeverity(ConflictSeverity severity) {
        return severity == ConflictSeverity.HIGH
                || severity == ConflictSeverity.CRITICAL
                || severity == ConflictSeverity.EMERGENCY;
    }

    private boolean isCriticalOrEmergency(ConflictSeverity severity) {
        return severity == ConflictSeverity.CRITICAL
                || severity == ConflictSeverity.EMERGENCY;
    }

    private ConflictType determineConflictType(Double heading1, Double heading2) {
        if (heading1 == null || heading2 == null) {
            return ConflictType.SEPARATION_MINIMUM;
        }
        double diff = Math.abs(heading1 - heading2);
        if (diff > 180.0) {
            diff = 360.0 - diff;
        }
        if (diff >= 140.0) {
            return ConflictType.HEAD_ON;
        } else if (diff >= 45.0) {
            return ConflictType.CONVERGENCE;
        }
        return ConflictType.SEPARATION_MINIMUM;
    }

    private double calculateHaversineDistance(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return EARTH_RADIUS_M * c;
    }

    private CpaResult calculateCpa(
            TelemetryBriefVm t1,
            TelemetryBriefVm t2,
            double effHorizThresholdM,
            double effVertThresholdM) {
        double speed1 = resolveDouble(t1.speed(), 0.0);
        double speed2 = resolveDouble(t2.speed(), 0.0);
        double heading1 = resolveDouble(t1.heading(), 0.0);
        double heading2 = resolveDouble(t2.heading(), 0.0);

        double lat1 = resolveDouble(t1.latitude(), 0.0);
        double lat2 = resolveDouble(t2.latitude(), 0.0);
        double lon1 = resolveDouble(t1.longitude(), 0.0);
        double lon2 = resolveDouble(t2.longitude(), 0.0);

        double midLatDeg = 0.5 * (lat1 + lat2);
        double dLonDeg = normalizeDeltaLon(lon2 - lon1);
        double latRad = Math.toRadians(midLatDeg);
        double dx = Math.toRadians(dLonDeg) * EARTH_RADIUS_M * Math.cos(latRad);
        double dy = Math.toRadians(lat2 - lat1) * EARTH_RADIUS_M;
        double enuDist = Math.hypot(dx, dy);
        double currentDistance = (Math.abs(midLatDeg) < 85.0 && enuDist < SHORT_RANGE_ENU_MAX_M)
                ? enuDist
                : calculateHaversineDistance(lat1, lon1, lat2, lon2);

        double alt1 = resolveDouble(t1.effectiveAltitudeM(), 0.0);
        double alt2 = resolveDouble(t2.effectiveAltitudeM(), 0.0);
        double rz = alt2 - alt1;

        double vx1 = speed1 * Math.sin(Math.toRadians(heading1));
        double vy1 = speed1 * Math.cos(Math.toRadians(heading1));
        double vx2 = speed2 * Math.sin(Math.toRadians(heading2));
        double vy2 = speed2 * Math.cos(Math.toRadians(heading2));
        double dvx = vx2 - vx1;
        double dvy = vy2 - vy1;
        double vz1 = resolveDouble(t1.verticalSpeed(), 0.0);
        double vz2 = resolveDouble(t2.verticalSpeed(), 0.0);
        double dvz = vz2 - vz1;

        double vHorizSq = dvx * dvx + dvy * dvy;
        double horizTcpa = 0.0;
        double horizDcpa = currentDistance;
        if (vHorizSq >= 1e-6) {
            double rawTcpa = -(dx * dvx + dy * dvy) / vHorizSq;
            if (rawTcpa > 0.0) {
                horizTcpa = rawTcpa;
                horizDcpa = Math.hypot(dx + dvx * horizTcpa, dy + dvy * horizTcpa);
            }
        }
        double horizProjVert = Math.abs(rz + dvz * horizTcpa);

        CylinderOverlap wellClear = solveCylinderOverlap(
                dx, dy, rz, dvx, dvy, dvz, effHorizThresholdM, effVertThresholdM, predictedTcpaMaxSec);
        CylinderOverlap acasRa = solveCylinderOverlap(
                dx, dy, rz, dvx, dvy, dvz, criticalHorizontalM, criticalVerticalM, acasRaTcpaSec);

        double reportedTcpa = horizTcpa;
        double reportedDcpa = horizDcpa;
        double reportedVert = horizProjVert;
        if (wellClear.overlaps()) {
            double wH = 1.0 / Math.max(1.0, effHorizThresholdM * effHorizThresholdM);
            double wV = 1.0 / Math.max(1.0, effVertThresholdM * effVertThresholdM);
            double denom = wH * vHorizSq + wV * dvz * dvz;
            double tMin;
            if (denom > 1e-12) {
                double num = -(wH * (dx * dvx + dy * dvy) + wV * rz * dvz);
                tMin = Math.max(wellClear.tIn(), Math.min(wellClear.tOut(), num / denom));
            } else {
                tMin = wellClear.tIn();
            }
            double dH = Math.hypot(dx + dvx * tMin, dy + dvy * tMin);
            double dV = Math.abs(rz + dvz * tMin);
            if (tMin > 0.0 && (dH >= effHorizThresholdM || dV >= effVertThresholdM)) {
                tMin = 0.5 * (wellClear.tIn() + wellClear.tOut());
                dH = Math.hypot(dx + dvx * tMin, dy + dvy * tMin);
                dV = Math.abs(rz + dvz * tMin);
            }
            reportedTcpa = tMin;
            reportedDcpa = dH;
            reportedVert = dV;
        }

        return new CpaResult(
                currentDistance,
                reportedTcpa,
                reportedDcpa,
                reportedVert,
                horizTcpa,
                horizDcpa,
                wellClear.overlaps(),
                wellClear.tIn(),
                wellClear.tOut(),
                acasRa.overlaps(),
                acasRa.tIn(),
                acasRa.tOut());
    }

    private static CylinderOverlap solveCylinderOverlap(
            double rx,
            double ry,
            double rz,
            double vx,
            double vy,
            double vz,
            double horizRadiusM,
            double vertHalfHeightM,
            double lookaheadSec) {
        if (lookaheadSec <= 0.0 || horizRadiusM <= 0.0 || vertHalfHeightM <= 0.0) {
            return new CylinderOverlap(false, 0.0, 0.0);
        }

        double tHIn;
        double tHOut;
        double a = vx * vx + vy * vy;
        double c = rx * rx + ry * ry - horizRadiusM * horizRadiusM;
        if (a < 1e-6) {
            if (c < 0.0) {
                tHIn = 0.0;
                tHOut = Double.POSITIVE_INFINITY;
            } else {
                return new CylinderOverlap(false, 0.0, 0.0);
            }
        } else {
            double bHalf = rx * vx + ry * vy;
            double disc = bHalf * bHalf - a * c;
            if (disc <= 0.0) {
                return new CylinderOverlap(false, 0.0, 0.0);
            }
            double sqrtDisc = Math.sqrt(disc);
            tHIn = (-bHalf - sqrtDisc) / a;
            tHOut = (-bHalf + sqrtDisc) / a;
        }

        double tVIn;
        double tVOut;
        if (Math.abs(vz) < 1e-6) {
            if (Math.abs(rz) < vertHalfHeightM) {
                tVIn = 0.0;
                tVOut = Double.POSITIVE_INFINITY;
            } else {
                return new CylinderOverlap(false, 0.0, 0.0);
            }
        } else {
            double t1 = (-vertHalfHeightM - rz) / vz;
            double t2 = (vertHalfHeightM - rz) / vz;
            tVIn = Math.min(t1, t2);
            tVOut = Math.max(t1, t2);
        }

        double tIn = Math.max(0.0, Math.max(tHIn, tVIn));
        double tOut = Math.min(lookaheadSec, Math.min(tHOut, tVOut));
        if (tIn < tOut) {
            return new CylinderOverlap(true, tIn, tOut);
        }
        return new CylinderOverlap(false, 0.0, 0.0);
    }

    private static double resolveDouble(Double value, double defaultValue) {
        return value != null ? value : defaultValue;
    }

    private record FlightWithTelemetry(FlightBriefVm flight, TelemetryBriefVm telemetry) {
    }

    private record CachedTelemetry(TelemetryBriefVm telemetry, Instant cachedAt) {
    }

    private record CachedActiveFlights(
            List<FlightBriefVm> flights,
            Map<String, FlightBriefVm> activeFlightsById,
            long fetchedAtMs) {
    }

    private record CachedAirspaceCheck(double lat, double lon, double alt, long checkedAtMs, AirspaceCheckResponseVm response) {
    }

    private record SnapshotThrottleState(long recordedAtMs, ConflictSeverity severity) {
    }

    private record PrecomputedRoute(List<StrategicTrajectoryPointVm> points, double[] cumulativeDistM, double totalDistM, double minLat, double maxLat, double minLon, double maxLon, double minAlt, double maxAlt) {
    }

    private record RouteSegment4D(
            double tStart,
            double tEnd,
            double x0,
            double y0,
            double z0,
            double vx,
            double vy,
            double vz,
            double lat0,
            double lon0,
            double latRate,
            double lonRate) {
    }

    private record SegmentConflictCandidate(
            double timeSec,
            double distHoriz,
            double distVert,
            double combinedDist,
            double midLat,
            double midLon,
            double midAlt) {
    }

    private record CylinderOverlap(boolean overlaps, double tIn, double tOut) {
    }

    private record CpaResult(
            double currentDistance,
            double tcpa,
            double dcpa,
            double projectedVertDist,
            double horizTcpa,
            double horizDcpa,
            boolean wellClearBreachPredicted,
            double wellClearEntrySec,
            double wellClearExitSec,
            boolean acasRaBreachPredicted,
            double acasRaEntrySec,
            double acasRaExitSec) {
    }

    private record LiveAutoResolveResult(
            List<ResolvedConflictContext> contexts,
            boolean flightACleared,
            boolean flightBCleared) {
    }

    private record AcasVerticalPlan(
            String climberFlightId,
            String climberDroneId,
            double climberTargetAlt,
            String descenderFlightId,
            String descenderDroneId,
            double descenderTargetAlt,
            Map<String, Object> actions) {
    }

    private record ResolvedConflictContext(
            String conflictId,
            String primaryFlightId,
            String secondaryFlightId,
            boolean wasAcasResolving,
            Map<String, Object> resolutionActions) {
    }

    private record PairEvaluationOutcome(
            String conflictId,
            boolean newlyCreated,
            boolean shouldAlert,
            boolean shouldTriggerEmergency,
            boolean shouldExecuteAcas) {
    }
}
