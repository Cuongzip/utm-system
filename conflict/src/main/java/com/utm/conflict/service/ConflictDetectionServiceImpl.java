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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Slf4j
public class ConflictDetectionServiceImpl implements ConflictDetectionService {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final int MAX_CACHED_TELEMETRY_FLIGHTS = 500;
    private static final long TELEMETRY_CACHE_TTL_SECONDS = 30L;
    private static final long ACTIVE_FLIGHTS_CACHE_TTL_MS = 3_000L;
    private static final long STRATEGIC_SAMPLE_STEP_SEC = 5L;
    private static final int MAX_STRATEGIC_SAMPLES = 2_000;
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
    private final Map<String, Instant> pairResolutionCooldownUntil = new ConcurrentHashMap<>();
    private final Map<String, Deque<PersistenceSample>> pairPersistenceWindows = new ConcurrentHashMap<>();
    private final Map<String, Instant> pairLastConflictAt = new ConcurrentHashMap<>();
    private final AtomicReference<CachedActiveFlights> activeFlightsCache = new AtomicReference<>();

    private record PersistenceSample(Instant timestamp, boolean hit) {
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

    @Override
    public void evaluateLiveTelemetry(TelemetryBriefVm incomingTelemetry) {
        if (incomingTelemetry == null || incomingTelemetry.latitude() == null
                || incomingTelemetry.longitude() == null || incomingTelemetry.effectiveAltitudeM() == null
                || incomingTelemetry.flightId() == null) {
            return;
        }
        double incomingEffAlt = incomingTelemetry.effectiveAltitudeM();

        cacheLatestTelemetry(incomingTelemetry.flightId(), incomingTelemetry);

        List<FlightBriefVm> activeFlights = fetchActiveFlightsCached();
        FlightBriefVm currentFlight = activeFlights.stream()
                .filter(f -> incomingTelemetry.flightId().equals(f.id()))
                .findFirst()
                .orElse(null);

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
        } else if (airspaceCheck != null) {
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
            if (resolvedIds != null) {
                for (String resolvedId : resolvedIds) {
                    autoResolveLinkedAlerts(resolvedId, "Flight exited restricted or non-compliant airspace band");
                    log.info("LIVE AIRSPACE BREACH AUTO-RESOLVED: Conflict {} cleared airspace band", resolvedId);
                }
            }
        }

        Set<String> activePartnerFlightIds = Collections.emptySet();
        Set<String> nonAcasPartnerFlightIds = Collections.emptySet();
        if (activeFlights.size() > 1) {
            List<Conflict> activePairsForFlight = conflictRepository.findActivePairConflictsForFlight(
                    incomingTelemetry.flightId(), ACTIVE_STATUSES);
            if (activePairsForFlight != null && !activePairsForFlight.isEmpty()) {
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
                        if (!isAlreadyAcasResolving(c)) {
                            nonAcasPartnerFlightIds.add(partnerId);
                        }
                    }
                }
            }
        }

        boolean incomingGroundOrPad = isGroundOrTerminalPadPhase(incomingTelemetry);
        for (FlightBriefVm otherFlight : activeFlights) {
            if (otherFlight.id().equals(incomingTelemetry.flightId())) {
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

            double distHoriz = calculateHaversineDistance(
                    incomingTelemetry.latitude(), incomingTelemetry.longitude(),
                    otherTelemetry.latitude(), otherTelemetry.longitude());
            double distVert = Math.abs(incomingEffAlt - otherEffAlt);
            CpaResult cpa = calculateCpa(incomingTelemetry, otherTelemetry);

            double sumHorizPaddingM = computeSumHorizontalPadding(incomingTelemetry, otherTelemetry);
            double sumVertPaddingM = computeSumVerticalPadding(incomingTelemetry, otherTelemetry);
            double effHorizThresholdM = horizontalThresholdM + sumHorizPaddingM;
            double effVertThresholdM = verticalThresholdM + sumVertPaddingM;
            String pairKey = canonicalPairKey(incomingTelemetry.flightId(), otherFlight.id());

            boolean isSeparationLoss = (distHoriz < effHorizThresholdM) && (distVert < effVertThresholdM);
            boolean isPredictedLoss = (cpa.tcpa() > 0.0 && cpa.tcpa() <= predictedTcpaMaxSec)
                    && (cpa.dcpa() < effHorizThresholdM)
                    && (cpa.projectedVertDist() < effVertThresholdM)
                    && (distHoriz < predictedMaxDistanceM);
            boolean immediateNmac = isImmediateNmac(distHoriz, distVert);
            boolean imminentAcasRa = isImminentAcasRa(distHoriz, distVert, cpa);

            if (isSeparationLoss || isPredictedLoss) {
                pairLastConflictAt.put(pairKey, Instant.now());
                int persistenceHits = recordPersistenceSample(pairKey, true);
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
                                otherFlight.id(), secondaryLabel, secondaryDroneId, otherEffAlt, sera)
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
                                    distHoriz, distVert, timeToConflict, severity);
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
                            distHoriz, distVert, timeToConflict, severity);
                    return new PairEvaluationOutcome(
                            newConflict != null ? newConflict.getId() : null,
                            true,
                            isAlertableSeverity(severity),
                            immediateNmac,
                            acasTriggered);
                });

                if (outcome != null && outcome.conflictId() != null) {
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
                recordPersistenceSample(pairKey, false);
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
        latestTelemetryCache.keySet().retainAll(activeFlightIds);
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
                } else if (activeConflict.getPrimaryFlightId() != null
                        && activeConflict.getSecondaryFlightId() != null) {
                    openPairByKey
                            .computeIfAbsent(
                                    canonicalPairKey(
                                            activeConflict.getPrimaryFlightId(),
                                            activeConflict.getSecondaryFlightId()),
                                    k -> new ArrayList<>())
                            .add(activeConflict);
                }
            }
        }

        int evaluatedPairs = 0;
        int newConflictsDetected = 0;
        int existingConflictsUpdated = 0;
        int resolvedConflictsCount = 0;
        Set<Conflict> handledOpenConflicts = Collections.newSetFromMap(new IdentityHashMap<>());

        for (FlightWithTelemetry ft : flightDataList) {
            AirspaceCheckResponseVm airspaceCheck = checkAirspaceCompliance(ft.telemetry());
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
                    handlePostClearOfConflict(ctx, activeFlights, "Conflicting flight completed or exited airspace");
                }
            }
        }

        if (flightDataList.size() >= 2) {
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

                    double f1EffAlt = f1.telemetry().effectiveAltitudeM();
                    double f2EffAlt = f2.telemetry().effectiveAltitudeM();
                    double distHoriz = calculateHaversineDistance(
                            f1.telemetry().latitude(), f1.telemetry().longitude(),
                            f2.telemetry().latitude(), f2.telemetry().longitude());
                    double distVert = Math.abs(f1EffAlt - f2EffAlt);

                    CpaResult cpa = calculateCpa(f1.telemetry(), f2.telemetry());
                    double sumHorizPaddingM = computeSumHorizontalPadding(f1.telemetry(), f2.telemetry());
                    double sumVertPaddingM = computeSumVerticalPadding(f1.telemetry(), f2.telemetry());
                    double effHorizThresholdM = horizontalThresholdM + sumHorizPaddingM;
                    double effVertThresholdM = verticalThresholdM + sumVertPaddingM;
                    String pairKey = canonicalPairKey(f1.flight().id(), f2.flight().id());

                    boolean isSeparationLoss = (distHoriz < effHorizThresholdM) && (distVert < effVertThresholdM);
                    boolean isPredictedLoss = (cpa.tcpa() > 0.0 && cpa.tcpa() <= predictedTcpaMaxSec)
                            && (cpa.dcpa() < effHorizThresholdM)
                            && (cpa.projectedVertDist() < effVertThresholdM)
                            && (distHoriz < predictedMaxDistanceM);
                    boolean immediateNmac = isImmediateNmac(distHoriz, distVert);
                    boolean imminentAcasRa = isImminentAcasRa(distHoriz, distVert, cpa);

                    List<Conflict> activeConflicts = openPairByKey.getOrDefault(
                            pairKey, Collections.emptyList());

                    if (isSeparationLoss || isPredictedLoss) {
                        pairLastConflictAt.put(pairKey, Instant.now());
                        int persistenceHits = recordPersistenceSample(pairKey, true);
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
                                        f2.flight().id(), f2Label, f2.flight().droneId(), f2EffAlt, sera)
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
                                            distHoriz, distVert, timeToConflict, severity);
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
                                        distHoriz, distVert, timeToConflict, severity);
                                return created;
                            });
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
                        recordPersistenceSample(pairKey, false);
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
        double candidateDist = computeRouteDistance(candidatePoints);
        ZonedDateTime reqStart = request.scheduledDeparture() != null ? request.scheduledDeparture()
                : ZonedDateTime.now();
        ZonedDateTime reqEnd = (request.scheduledArrival() != null && request.scheduledArrival().isAfter(reqStart))
                ? request.scheduledArrival()
                : reqStart.plusSeconds(Math.max(60L, (long) Math.ceil(candidateDist / speedMps)));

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

            ZonedDateTime otherStart = other.scheduledDeparture() != null ? other.scheduledDeparture() : reqStart;
            double otherDist = computeRouteDistance(otherPoints);
            ZonedDateTime otherEnd = (other.scheduledArrival() != null && other.scheduledArrival().isAfter(otherStart))
                    ? other.scheduledArrival()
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
            long overlapSec = Duration.between(overlapStart, overlapEnd).getSeconds();
            long stepSec = Math.max(STRATEGIC_SAMPLE_STEP_SEC,
                    (long) Math.ceil((double) overlapSec / MAX_STRATEGIC_SAMPLES));

            TrajectoryConflictDetailVm worstConflict = null;
            double minCombinedDist = Double.MAX_VALUE;

            for (long offset = 0; offset <= overlapSec; offset += stepSec) {
                ZonedDateTime sampleTime = overlapStart.plusSeconds(offset);
                double f1 = fractionInWindow(reqStart, reqEnd, sampleTime);
                double f2 = fractionInWindow(otherStart, otherEnd, sampleTime);

                StrategicTrajectoryPointVm p1 = interpolatePoint(candidatePoints, candidateDist, f1);
                StrategicTrajectoryPointVm p2 = interpolatePoint(otherPoints, otherDist, f2);

                double distHoriz = calculateHaversineDistance(p1.lat(), p1.lon(), p2.lat(), p2.lon());
                double distVert = Math.abs(p1.alt() - p2.alt());
                if (distHoriz < effectiveHorizM && distVert < effectiveVertM) {
                    double combined = Math.hypot(distHoriz, distVert * 5.0);
                    if (combined < minCombinedDist) {
                        minCombinedDist = combined;
                        ConflictSeverity sev = determineSeverity(distHoriz, distVert);
                        worstConflict = new TrajectoryConflictDetailVm(
                                other.id(),
                                other.flightNumber(),
                                Math.round(distHoriz * 10.0) / 10.0,
                                Math.round(distVert * 10.0) / 10.0,
                                sampleTime,
                                (p1.lat() + p2.lat()) / 2.0,
                                (p1.lon() + p2.lon()) / 2.0,
                                (p1.alt() + p2.alt()) / 2.0,
                                sev.getValue(),
                                String.format(Locale.US,
                                        "Predicted 4D Volume4D overlap with %s at %s (horiz=%.1fm < %.0fm, vert=%.1fm < %.0fm; %s)",
                                        other.flightNumber() != null ? other.flightNumber() : other.id(),
                                        sampleTime, distHoriz, effectiveHorizM, distVert, effectiveVertM, arbitration),
                                blocking,
                                arbitration,
                                candidatePriority,
                                otherPriority);
                    }
                }
            }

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
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=0";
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

    private double computeRouteDistance(List<StrategicTrajectoryPointVm> points) {
        double total = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            total += calculateHaversineDistance(
                    points.get(i).lat(), points.get(i).lon(),
                    points.get(i + 1).lat(), points.get(i + 1).lon());
        }
        return total;
    }

    private double fractionInWindow(ZonedDateTime start, ZonedDateTime end, ZonedDateTime target) {
        long total = Math.max(1L, Duration.between(start, end).getSeconds());
        long elapsed = Duration.between(start, target).getSeconds();
        return Math.max(0.0, Math.min(1.0, (double) elapsed / total));
    }

    private StrategicTrajectoryPointVm interpolatePoint(
            List<StrategicTrajectoryPointVm> points, double totalDist, double fraction) {
        if (fraction <= 0.0 || points.size() == 1) {
            return points.getFirst();
        }
        if (fraction >= 1.0) {
            return points.getLast();
        }
        if (totalDist <= 0.001) {
            return points.getFirst();
        }
        double targetDist = totalDist * fraction;
        double acc = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            StrategicTrajectoryPointVm p1 = points.get(i);
            StrategicTrajectoryPointVm p2 = points.get(i + 1);
            double seg = calculateHaversineDistance(p1.lat(), p1.lon(), p2.lat(), p2.lon());
            if (acc + seg >= targetDist && seg > 0.001) {
                double localFrac = (targetDist - acc) / seg;
                return new StrategicTrajectoryPointVm(
                        p1.lat() + localFrac * (p2.lat() - p1.lat()),
                        p1.lon() + localFrac * (p2.lon() - p1.lon()),
                        p1.alt() + localFrac * (p2.alt() - p1.alt()));
            }
            acc += seg;
        }
        return points.getLast();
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
            ConflictSeverity severity) {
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

    private List<FlightBriefVm> fetchActiveFlightsCached() {
        CachedActiveFlights cached = activeFlightsCache.get();
        long nowMs = System.currentTimeMillis();
        if (cached != null && (nowMs - cached.fetchedAtMs()) < ACTIVE_FLIGHTS_CACHE_TTL_MS) {
            return cached.flights();
        }
        return fetchActiveFlights();
    }

    private List<FlightBriefVm> fetchActiveFlights() {
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?status=active,diverted&limit=0";
            FlightListBriefVm response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(FlightListBriefVm.class);
            List<FlightBriefVm> items = response != null && response.items() != null
                    ? response.items()
                    : Collections.emptyList();
            activeFlightsCache.set(new CachedActiveFlights(items, System.currentTimeMillis()));
            return items;
        } catch (Exception ex) {
            log.warn("Failed to query active flights from flight service: {}", ex.getMessage());
            return Collections.emptyList();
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
            latestTelemetryCache.entrySet().removeIf(entry -> entry.getValue().cachedAt().isBefore(cutoff));
            if (latestTelemetryCache.size() >= MAX_CACHED_TELEMETRY_FLIGHTS) {
                latestTelemetryCache.clear();
            }
        }
        latestTelemetryCache.put(flightId, new CachedTelemetry(telemetry, now));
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

    private AirspaceCheckResponseVm checkAirspaceCompliance(TelemetryBriefVm telemetry) {
        Double effAlt = telemetry != null ? telemetry.effectiveAltitudeM() : null;
        try {
            String url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check";
            return restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AirspaceCheckPostVm(telemetry.latitude(), telemetry.longitude(), effAlt))
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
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
                && cpa.tcpa() > 0.0
                && cpa.tcpa() <= acasRaTcpaSec
                && cpa.dcpa() < criticalHorizontalM
                && cpa.projectedVertDist() < criticalVerticalM
                && distHoriz < acasRaMaxDistanceM;
    }

    private boolean isHorizontallyClearOfConflict(double distHoriz, CpaResult cpa, double sumHorizPaddingM) {
        double effHoriz = horizontalThresholdM + sumHorizPaddingM;
        return distHoriz > (effHoriz + 50.0)
                && (cpa == null || cpa.tcpa() <= 0.0 || cpa.dcpa() >= effHoriz);
    }

    private boolean isVerticallyClearOfConflict(double distVert, CpaResult cpa, double sumVertPaddingM) {
        double effVert = verticalThresholdM + sumVertPaddingM;
        return distVert >= (effVert + 10.0)
                && (cpa == null || cpa.tcpa() <= 0.0 || cpa.projectedVertDist() >= effVert);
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

    private int recordPersistenceSample(String pairKey, boolean hit) {
        if (pairKey == null) {
            return hit ? 1 : 0;
        }
        int windowN = Math.max(1, daaPersistenceN);
        Instant now = Instant.now();
        Instant sampleCutoff = now.minusMillis((long) (Math.max(daaPersistenceTimeSec * 2.0, 15.0) * 1000.0));
        Deque<PersistenceSample> queue = pairPersistenceWindows.computeIfAbsent(pairKey, k -> new ArrayDeque<>());
        synchronized (queue) {
            while (!queue.isEmpty() && queue.peekFirst().timestamp().isBefore(sampleCutoff)) {
                queue.removeFirst();
            }
            queue.addLast(new PersistenceSample(now, hit));
            while (queue.size() > windowN) {
                queue.removeFirst();
            }
            int hits = 0;
            for (PersistenceSample sample : queue) {
                if (sample.hit()) {
                    hits++;
                }
            }
            return hits;
        }
    }

    private boolean isPersistenceQualifiedForCreation(
            String pairKey,
            int persistenceHits,
            boolean isSeparationLoss,
            boolean immediateNmac,
            boolean imminentAcasRa,
            CpaResult cpa) {
        if (immediateNmac || imminentAcasRa || isSeparationLoss || cpa == null || cpa.tcpa() <= 45.0) {
            return true;
        }
        if (persistenceHits >= Math.max(1, daaPersistenceM)) {
            return true;
        }
        Deque<PersistenceSample> queue = pairPersistenceWindows.get(pairKey);
        if (queue == null) {
            return false;
        }
        synchronized (queue) {
            Instant firstHit = null;
            Instant lastHit = null;
            for (PersistenceSample sample : queue) {
                if (sample.hit()) {
                    if (firstHit == null) {
                        firstHit = sample.timestamp();
                    }
                    lastHit = sample.timestamp();
                }
            }
            if (firstHit != null && lastHit != null) {
                double spanSec = Duration.between(firstHit, lastHit).toMillis() / 1000.0;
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
        pairResolutionCooldownUntil.entrySet().removeIf(e -> now.isAfter(e.getValue()));
        pairPersistenceWindows.keySet().removeIf(k -> !isPairKeyActive(k, activeFlightIds));
        Instant lastCutoff = now.minusMillis((long) (Math.max(daaHysteresisTimeSec * 4.0, 60.0) * 1000.0));
        pairLastConflictAt.entrySet().removeIf(
                e -> !isPairKeyActive(e.getKey(), activeFlightIds) && e.getValue().isBefore(lastCutoff));
        if (pairPersistenceWindows.size() > 512) {
            pairPersistenceWindows.clear();
        }
        if (pairLastConflictAt.size() > 512) {
            pairLastConflictAt.clear();
        }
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
        List<ResolvedConflictContext> resolvedContexts = runInTransactionResult(() -> {
            List<Conflict> activeConflicts = conflictRepository.findActiveBetweenFlights(
                    flightAId, flightBId, ACTIVE_STATUSES);
            List<ResolvedConflictContext> contexts = new ArrayList<>();
            for (Conflict existing : activeConflicts) {
                if (!allowResolveAcas && isAlreadyAcasResolving(existing)) {
                    continue;
                }
                if (isWithinHysteresisHold(existing)) {
                    continue;
                }
                contexts.add(toResolvedContext(existing));
                conflictDetectionMapper.resolveConflictAuto(existing, "SYSTEM_AUTO");
                conflictRepository.save(existing);
                log.info("LIVE CONFLICT AUTO-RESOLVED: Conflict {} ({})", existing.getId(), reason);
            }
            return contexts;
        });
        if (resolvedContexts != null) {
            for (ResolvedConflictContext ctx : resolvedContexts) {
                handlePostClearOfConflict(ctx, activeFlights, reason);
            }
        }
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
            SeraRightOfWayEvaluator.Decision sera) {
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

            boolean climb = yieldAlt >= keeperAlt;
            double targetAlt = climb
                    ? Math.min(145.0, Math.max(Math.round(yieldAlt + 35.0), Math.round(keeperAlt + 45.0)))
                    : Math.max(35.0, Math.min(Math.round(yieldAlt - 35.0), Math.round(keeperAlt - 45.0)));
            if (climb && Math.abs(targetAlt - keeperAlt) < 40.0 && keeperAlt - 45.0 >= 35.0) {
                climb = false;
                targetAlt = Math.max(35.0, Math.round(keeperAlt - 45.0));
            } else if (!climb && Math.abs(keeperAlt - targetAlt) < 40.0 && keeperAlt + 45.0 <= 145.0) {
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

    private CpaResult calculateCpa(TelemetryBriefVm t1, TelemetryBriefVm t2) {
        double speed1 = resolveDouble(t1.speed(), 0.0);
        double speed2 = resolveDouble(t2.speed(), 0.0);
        double heading1 = resolveDouble(t1.heading(), 0.0);
        double heading2 = resolveDouble(t2.heading(), 0.0);

        double lat1 = resolveDouble(t1.latitude(), 0.0);
        double lat2 = resolveDouble(t2.latitude(), 0.0);
        double lon1 = resolveDouble(t1.longitude(), 0.0);
        double lon2 = resolveDouble(t2.longitude(), 0.0);

        double latRad = Math.toRadians((lat1 + lat2) / 2.0);
        double dx = Math.toRadians(lon2 - lon1) * EARTH_RADIUS_M * Math.cos(latRad);
        double dy = Math.toRadians(lat2 - lat1) * EARTH_RADIUS_M;
        double currentDistance = Math.hypot(dx, dy);
        double alt1 = resolveDouble(t1.effectiveAltitudeM(), 0.0);
        double alt2 = resolveDouble(t2.effectiveAltitudeM(), 0.0);
        double currentVertDist = Math.abs(alt2 - alt1);

        if (speed1 < 0.1 && speed2 < 0.1) {
            return new CpaResult(0.0, currentDistance, currentVertDist);
        }

        double vx1 = speed1 * Math.sin(Math.toRadians(heading1));
        double vy1 = speed1 * Math.cos(Math.toRadians(heading1));
        double vx2 = speed2 * Math.sin(Math.toRadians(heading2));
        double vy2 = speed2 * Math.cos(Math.toRadians(heading2));

        double dvx = vx2 - vx1;
        double dvy = vy2 - vy1;
        double vrelSq = dvx * dvx + dvy * dvy;

        if (vrelSq < 0.01) {
            return new CpaResult(0.0, currentDistance, currentVertDist);
        }

        double tcpa = -(dx * dvx + dy * dvy) / vrelSq;
        if (tcpa <= 0.0) {
            return new CpaResult(0.0, currentDistance, currentVertDist);
        }
        double dcpa = Math.hypot(dx + dvx * tcpa, dy + dvy * tcpa);
        double vz1 = resolveDouble(t1.verticalSpeed(), 0.0);
        double vz2 = resolveDouble(t2.verticalSpeed(), 0.0);
        double projectedVertDist = Math.abs((alt2 + vz2 * tcpa) - (alt1 + vz1 * tcpa));
        return new CpaResult(tcpa, dcpa, projectedVertDist);
    }

    private static double resolveDouble(Double value, double defaultValue) {
        return value != null ? value : defaultValue;
    }

    private record FlightWithTelemetry(FlightBriefVm flight, TelemetryBriefVm telemetry) {
    }

    private record CachedTelemetry(TelemetryBriefVm telemetry, Instant cachedAt) {
    }

    private record CachedActiveFlights(List<FlightBriefVm> flights, long fetchedAtMs) {
    }

    private record CpaResult(double tcpa, double dcpa, double projectedVertDist) {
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
