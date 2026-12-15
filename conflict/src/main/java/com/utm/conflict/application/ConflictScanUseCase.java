package com.utm.conflict.application;

import com.utm.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictScanResultVm;
import com.utm.conflict.application.AirspaceBreachUseCase.FlightTelemetryPair;
import com.utm.conflict.application.AirspaceBreachUseCase.ScanAirspaceOutcome;
import com.utm.conflict.application.PairConflictPersistenceHandler.PairEvaluationOutcome;
import com.utm.conflict.application.PairConflictSideEffectDispatcher.ResolvedConflictContext;
import com.utm.conflict.application.port.ConflictStateStore;
import com.utm.conflict.domain.model.AcasVerticalPlan;
import com.utm.conflict.domain.model.ConflictStatus;
import com.utm.conflict.domain.model.ConflictType;
import com.utm.conflict.domain.model.EncounterGeometry;
import com.utm.conflict.domain.model.PairSeparationAssessment;
import com.utm.conflict.domain.model.SeparationThresholds;
import com.utm.conflict.domain.model.TelemetrySample;
import com.utm.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.conflict.domain.policy.PairPersistencePolicy;
import com.utm.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.conflict.infrastructure.client.ConflictAlertClient;
import com.utm.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.conflict.infrastructure.persistence.repository.ConflictRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Slf4j
public class ConflictScanUseCase {

    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED, ConflictStatus.NOTIFIED, ConflictStatus.ACKNOWLEDGED, ConflictStatus.RESOLVING);

    private final ConflictRepository conflictRepository;
    private final ConflictDetectionMapper conflictDetectionMapper;
    private final ConflictTelemetryClient telemetryClient;
    private final ConflictAlertClient alertClient;
    private final ActiveFlightSnapshotProvider activeFlightSnapshotProvider;
    private final AirspaceBreachUseCase airspaceBreachUseCase;
    private final PairConflictPersistenceHandler pairPersistenceHandler;
    private final PairConflictResolutionHandler pairResolutionHandler;
    private final PairConflictSideEffectDispatcher sideEffectDispatcher;
    private final ConflictStateStore stateStore;
    private final ConflictDomainAdapter domainAdapter;
    private final LiveSeparationEvaluator separationEvaluator;
    private final SeraPriorityPolicy seraPriorityPolicy;
    private final PairPersistencePolicy persistencePolicy;
    private final ConflictThresholdsProperties thresholdsProperties;
    private final Clock clock;

    public ConflictScanUseCase(
            ConflictRepository conflictRepository,
            ConflictDetectionMapper conflictDetectionMapper,
            ConflictTelemetryClient telemetryClient,
            ConflictAlertClient alertClient,
            ActiveFlightSnapshotProvider activeFlightSnapshotProvider,
            AirspaceBreachUseCase airspaceBreachUseCase,
            PairConflictPersistenceHandler pairPersistenceHandler,
            PairConflictResolutionHandler pairResolutionHandler,
            PairConflictSideEffectDispatcher sideEffectDispatcher,
            ConflictStateStore stateStore,
            ConflictDomainAdapter domainAdapter,
            LiveSeparationEvaluator separationEvaluator,
            SeraPriorityPolicy seraPriorityPolicy,
            PairPersistencePolicy persistencePolicy,
            ConflictThresholdsProperties thresholdsProperties,
            Clock clock) {
        this.conflictRepository = conflictRepository;
        this.conflictDetectionMapper = conflictDetectionMapper;
        this.telemetryClient = telemetryClient;
        this.alertClient = alertClient;
        this.activeFlightSnapshotProvider = activeFlightSnapshotProvider;
        this.airspaceBreachUseCase = airspaceBreachUseCase;
        this.pairPersistenceHandler = pairPersistenceHandler;
        this.pairResolutionHandler = pairResolutionHandler;
        this.sideEffectDispatcher = sideEffectDispatcher;
        this.stateStore = stateStore;
        this.domainAdapter = domainAdapter;
        this.separationEvaluator = separationEvaluator;
        this.seraPriorityPolicy = seraPriorityPolicy;
        this.persistencePolicy = persistencePolicy;
        this.thresholdsProperties = thresholdsProperties;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public ConflictScanResultVm runConflictScan() {
        List<FlightBriefVm> activeFlights = activeFlightSnapshotProvider.fetchFreshFlights();
        if (activeFlights.isEmpty()) {
            stateStore.clearTelemetryAndSpatialState();
            return conflictDetectionMapper.toScanResultVm(0, 0, 0, 0, 0, ZonedDateTime.now(clock));
        }
        SeparationThresholds thresholds = thresholdsProperties.toSeparationThresholds();
        Set<String> activeFlightIds = new HashSet<>();
        Map<String, TelemetryBriefVm> activeTelByFlight = telemetryClient.getActiveTelemetryByFlight();
        List<FlightTelemetryPair> flightDataList = new ArrayList<>();
        for (FlightBriefVm flight : activeFlights) {
            activeFlightIds.add(flight.id());
            TelemetryBriefVm tel = activeTelByFlight.get(flight.id());
            if (tel == null) tel = telemetryClient.getLatestTelemetry(flight.id());
            if (tel != null && tel.latitude() != null && tel.longitude() != null && tel.effectiveAltitudeM() != null) {
                stateStore.cacheLatestTelemetry(flight.id(), tel, thresholds);
                flightDataList.add(new FlightTelemetryPair(flight, tel));
            }
        }
        stateStore.retainActiveTelemetryEntries(activeFlightIds);
        stateStore.pruneStaleState(activeFlightIds, thresholds);

        List<Conflict> openAllActive = conflictRepository.findByStatusInOrderByDetectedAtDesc(ACTIVE_STATUSES);
        Map<String, List<Conflict>> openAirspaceByFlight = new LinkedHashMap<>();
        Map<String, List<Conflict>> openPairByKey = new LinkedHashMap<>();
        indexOpenConflicts(openAllActive, openAirspaceByFlight, openPairByKey);
        stateStore.markPairConflictCacheInitialized();

        Set<Conflict> handledOpenConflicts = Collections.newSetFromMap(new IdentityHashMap<>());
        ScanAirspaceOutcome airspaceOutcome = airspaceBreachUseCase.evaluateScanAirspaceBatch(
                flightDataList, openAirspaceByFlight, handledOpenConflicts);
        int newConflicts = airspaceOutcome.newConflictsDetected();
        int resolvedConflicts = airspaceOutcome.resolvedConflictsCount()
                + resolveOrphanedConflicts(openAllActive, handledOpenConflicts, activeFlightIds, activeFlights);
        stateStore.retainOpenAirspaceBreaches(activeFlightIds);
        stateStore.retainActivePairFlights(activeFlightIds);

        int[] counters = evaluateScanPairs(flightDataList, openPairByKey, activeFlights, thresholds);
        return conflictDetectionMapper.toScanResultVm(
                flightDataList.size(), counters[0], newConflicts + counters[1], counters[2],
                resolvedConflicts + counters[3], ZonedDateTime.now(clock));
    }

    private void indexOpenConflicts(
            List<Conflict> openAllActive, Map<String, List<Conflict>> openAirspace, Map<String, List<Conflict>> openPairs) {
        if (openAllActive == null) return;
        for (Conflict c : openAllActive) {
            if (c.getSecondaryFlightId() == null && c.getConflictType() == ConflictType.AIRSPACE_BREACH
                    && c.getPrimaryFlightId() != null) {
                openAirspace.computeIfAbsent(c.getPrimaryFlightId(), k -> new ArrayList<>()).add(c);
                stateStore.markOpenAirspaceBreach(c.getPrimaryFlightId());
            } else if (c.getPrimaryFlightId() != null && c.getSecondaryFlightId() != null) {
                String key = separationEvaluator.canonicalPairKey(c.getPrimaryFlightId(), c.getSecondaryFlightId());
                openPairs.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
                stateStore.markActivePairFlight(c.getPrimaryFlightId());
                stateStore.markActivePairFlight(c.getSecondaryFlightId());
            }
        }
    }

    private int resolveOrphanedConflicts(
            List<Conflict> openAllActive, Set<Conflict> handled, Set<String> activeIds, List<FlightBriefVm> activeFlights) {
        if (openAllActive == null) return 0;
        int resolved = 0;
        for (Conflict open : openAllActive) {
            if (handled.contains(open)) continue;
            if (open.getSecondaryFlightId() == null && open.getConflictType() == ConflictType.AIRSPACE_BREACH
                    && open.getPrimaryFlightId() != null && !activeIds.contains(open.getPrimaryFlightId())) {
                pairResolutionHandler.resolveOrphanedConflict(open);
                resolved++;
                alertClient.autoResolveByConflict(open.getId(), "Flight completed or left active airspace");
            } else if (open.getSecondaryFlightId() != null
                    && (!activeIds.contains(open.getPrimaryFlightId()) || !activeIds.contains(open.getSecondaryFlightId()))) {
                ResolvedConflictContext ctx = pairResolutionHandler.resolveOrphanedConflict(open);
                resolved++;
                stateStore.clearSnapshotThrottle(open.getId());
                sideEffectDispatcher.handlePostClearOfConflict(ctx, activeFlights, "Conflicting flight completed or exited airspace");
            }
        }
        return resolved;
    }

    private int[] evaluateScanPairs(
            List<FlightTelemetryPair> flightDataList, Map<String, List<Conflict>> openPairByKey,
            List<FlightBriefVm> activeFlights, SeparationThresholds thresholds) {
        int evaluatedPairs = 0;
        int newConflicts = 0;
        int updatedConflicts = 0;
        int resolvedConflicts = 0;
        if (flightDataList.size() < 2) {
            return new int[]{0, 0, 0, 0};
        }
        double maxPairRangeM = Math.max(
                Math.max(thresholds.horizontalThresholdM() + LiveSeparationEvaluator.MAX_SUM_HORIZ_PADDING_M, thresholds.predictedMaxDistanceM()),
                Math.max(thresholds.criticalHorizontalM(), thresholds.acasRaMaxDistanceM()));
        for (int i = 0; i < flightDataList.size(); i++) {
            for (int j = i + 1; j < flightDataList.size(); j++) {
                FlightTelemetryPair f1 = flightDataList.get(i);
                FlightTelemetryPair f2 = flightDataList.get(j);
                TelemetrySample s1 = domainAdapter.toTelemetrySample(f1.telemetry());
                TelemetrySample s2 = domainAdapter.toTelemetrySample(f2.telemetry());
                String pairKey = separationEvaluator.canonicalPairKey(f1.flight().id(), f2.flight().id());
                List<Conflict> activeConflicts = openPairByKey.getOrDefault(pairKey, Collections.emptyList());

                if (separationEvaluator.isGroundOrTerminalPadPhase(s1) || separationEvaluator.isGroundOrTerminalPadPhase(s2)) {
                    if (!activeConflicts.isEmpty()) {
                        resolvedConflicts += pairResolutionHandler.resolveScanPairConflicts(
                                activeConflicts, activeFlights, "Flight entered ground or terminal pad phase", -1.0, -1.0);
                    }
                    continue;
                }
                evaluatedPairs++;
                if (activeConflicts.isEmpty() && !separationEvaluator.pointsWithinHorizontalAabb(
                        s1.latitude(), s1.longitude(), s2.latitude(), s2.longitude(), maxPairRangeM)) {
                    pairPersistenceHandler.recordPersistenceSample(pairKey, f1.flight().id(), s1, f2.flight().id(), s2, null, false, thresholds);
                    continue;
                }
                PairSeparationAssessment a = separationEvaluator.assessPair(s1, s2, thresholds);
                if (a.activeViolation()) {
                    stateStore.markPairLastConflict(pairKey, clock.instant());
                    int hits = pairPersistenceHandler.recordPersistenceSample(pairKey, f1.flight().id(), s1, f2.flight().id(), s2, null, true, thresholds);
                    SeraPriorityPolicy.Decision sera = seraPriorityPolicy.evaluate(
                            seraPriorityPolicy.participant(domainAdapter.toFlightCandidate(f1.flight()), s1, false),
                            seraPriorityPolicy.participant(domainAdapter.toFlightCandidate(f2.flight()), s2, false));
                    ConflictType type = sera.encounterGeometry() != EncounterGeometry.UNKNOWN
                            ? seraPriorityPolicy.toConflictType(sera.encounterGeometry())
                            : separationEvaluator.determineConflictType(s1.headingDeg(), s2.headingDeg());
                    String l1 = labelOf(f1.flight());
                    String l2 = labelOf(f2.flight());
                    AcasVerticalPlan acas = a.imminentAcasRa()
                            ? separationEvaluator.computeCoordinatedVerticalPlan(
                                    f1.flight().id(), l1, f1.flight().droneId(), s1.effectiveAltitudeM(),
                                    f2.flight().id(), l2, f2.flight().droneId(), s2.effectiveAltitudeM(),
                                    sera, a.cpa(), thresholds.criticalVerticalM())
                            : null;
                    if (!activeConflicts.isEmpty()) {
                        PairEvaluationOutcome out = pairPersistenceHandler.updateScanActivePair(
                                activeConflicts, f1.flight(), f1.telemetry(), f2.flight(), f2.telemetry(), a, sera, hits, acas);
                        updatedConflicts += activeConflicts.size();
                        dispatchScanSideEffects(out, f1, f2, l1, l2, a, acas, thresholds);
                    } else if ((a.immediateNmac() || !stateStore.isInResolutionGraceWindow(pairKey))
                            && persistencePolicy.isQualifiedForCreation(stateStore.getPairPersistence(pairKey), hits,
                                    a.separationLoss(), a.immediateNmac(), a.imminentAcasRa(), a.cpa(), thresholds)) {
                        PairEvaluationOutcome out = pairPersistenceHandler.createScanPairConflict(
                                f1.flight(), f1.telemetry(), f2.flight(), f2.telemetry(), a, sera, type, l1, l2, hits, acas);
                        if (out != null && out.conflictId() != null) {
                            stateStore.markActivePairFlight(f1.flight().id());
                            stateStore.markActivePairFlight(f2.flight().id());
                        }
                        newConflicts++;
                        dispatchScanSideEffects(out, f1, f2, l1, l2, a, acas, thresholds);
                    }
                } else {
                    pairPersistenceHandler.recordPersistenceSample(pairKey, f1.flight().id(), s1, f2.flight().id(), s2, null, false, thresholds);
                    if (!activeConflicts.isEmpty() && (a.horizontallyClear() || a.verticallyClear())) {
                        List<Conflict> clearable = activeConflicts.stream()
                                .filter(c -> a.horizontallyClear() || !pairResolutionHandler.isAlreadyAcasResolving(c))
                                .filter(c -> !pairResolutionHandler.isWithinHysteresisHold(c, thresholds))
                                .toList();
                        if (!clearable.isEmpty()) {
                            resolvedConflicts += pairResolutionHandler.resolveScanPairConflicts(
                                    clearable, activeFlights, "Flights cleared safe separation buffer", a.distHorizM(), a.distVertM());
                        }
                    }
                }
            }
        }
        return new int[]{evaluatedPairs, newConflicts, updatedConflicts, resolvedConflicts};
    }

    private void dispatchScanSideEffects(
            PairEvaluationOutcome out, FlightTelemetryPair f1, FlightTelemetryPair f2, String l1, String l2,
            PairSeparationAssessment a, AcasVerticalPlan acas, SeparationThresholds t) {
        if (out == null || out.conflictId() == null) return;
        if (out.shouldExecuteAcas() && acas != null) {
            sideEffectDispatcher.dispatchAcasAvoidanceCommands(out.conflictId(), acas);
        }
        if (out.shouldAlert()) {
            sideEffectDispatcher.dispatchPairProximityAlert(f1.flight().droneId(), f1.flight().id(), out.conflictId(),
                    l2, a.severity(), a.separationLoss(), a.distHorizM(), a.cpa(), t.horizontalThresholdM());
        }
        if (out.shouldTriggerEmergency()) {
            sideEffectDispatcher.triggerPairNmacAudit(f1.flight().droneId(), f1.flight().id(), l1,
                    f2.flight().droneId(), f2.flight().id(), l2, out.conflictId(), acas,
                    f1.telemetry().latitude(), f1.telemetry().longitude(), f1.telemetry().altitude(),
                    f2.telemetry().latitude(), f2.telemetry().longitude(), f2.telemetry().altitude(),
                    a.distHorizM(), a.distVertM());
        }
    }

    private static String labelOf(FlightBriefVm f) {
        return f.flightNumber() != null && !f.flightNumber().isBlank() ? f.flightNumber() : f.id();
    }
}
