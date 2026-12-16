package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.application.ActiveFlightSnapshotProvider.CachedActiveFlights;
import com.utm.safety.conflict.application.PairConflictPersistenceHandler.PairEvaluationOutcome;
import com.utm.safety.conflict.application.port.ConflictStateStore;
import com.utm.safety.conflict.application.port.ConflictStateStore.ActivePairPartners;
import com.utm.safety.conflict.domain.model.AcasVerticalPlan;
import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.PairSeparationAssessment;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.safety.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Slf4j
public class LiveConflictEvaluationUseCase {

    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED, ConflictStatus.NOTIFIED, ConflictStatus.ACKNOWLEDGED, ConflictStatus.RESOLVING);

    private final ConflictRepository conflictRepository;
    private final ConflictTelemetryClient telemetryClient;
    private final ActiveFlightSnapshotProvider activeFlightSnapshotProvider;
    private final AirspaceBreachUseCase airspaceBreachUseCase;
    private final PairConflictPersistenceHandler pairPersistenceHandler;
    private final PairConflictResolutionHandler pairResolutionHandler;
    private final PairConflictSideEffectDispatcher sideEffectDispatcher;
    private final ConflictStateStore stateStore;
    private final ConflictDomainAdapter domainAdapter;
    private final LiveSeparationEvaluator separationEvaluator;
    private final SeraPriorityPolicy seraPriorityPolicy;
    private final ConflictThresholdsProperties thresholdsProperties;
    private final Clock clock;

    public LiveConflictEvaluationUseCase(
            ConflictRepository conflictRepository, ConflictTelemetryClient telemetryClient,
            ActiveFlightSnapshotProvider activeFlightSnapshotProvider, AirspaceBreachUseCase airspaceBreachUseCase,
            PairConflictPersistenceHandler pairPersistenceHandler, PairConflictResolutionHandler pairResolutionHandler,
            PairConflictSideEffectDispatcher sideEffectDispatcher, ConflictStateStore stateStore,
            ConflictDomainAdapter domainAdapter, LiveSeparationEvaluator separationEvaluator,
            SeraPriorityPolicy seraPriorityPolicy, ConflictThresholdsProperties thresholdsProperties, Clock clock) {
        this.conflictRepository = conflictRepository;
        this.telemetryClient = telemetryClient;
        this.activeFlightSnapshotProvider = activeFlightSnapshotProvider;
        this.airspaceBreachUseCase = airspaceBreachUseCase;
        this.pairPersistenceHandler = pairPersistenceHandler;
        this.pairResolutionHandler = pairResolutionHandler;
        this.sideEffectDispatcher = sideEffectDispatcher;
        this.stateStore = stateStore;
        this.domainAdapter = domainAdapter;
        this.separationEvaluator = separationEvaluator;
        this.seraPriorityPolicy = seraPriorityPolicy;
        this.thresholdsProperties = thresholdsProperties;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void hydrateActiveConflictSets() {
        try {
            List<Conflict> openConflicts = conflictRepository.findByStatusInOrderByDetectedAtDesc(ACTIVE_STATUSES);
            if (openConflicts != null) {
                for (Conflict c : openConflicts) {
                    if (c.getSecondaryFlightId() == null && c.getConflictType() == ConflictType.AIRSPACE_BREACH
                            && c.getPrimaryFlightId() != null) {
                        stateStore.markOpenAirspaceBreach(c.getPrimaryFlightId());
                    } else if (c.getPrimaryFlightId() != null && c.getSecondaryFlightId() != null) {
                        stateStore.markActivePairFlight(c.getPrimaryFlightId());
                        stateStore.markActivePairFlight(c.getSecondaryFlightId());
                    }
                }
            }
            stateStore.markPairConflictCacheInitialized();
        } catch (Exception ex) {
            log.warn("Could not hydrate active conflict flight sets: {}", ex.getMessage());
        }
    }

    public void trackActiveConflict(String primaryFlightId, String secondaryFlightId, boolean airspaceBreach) {
        if (airspaceBreach && primaryFlightId != null && !primaryFlightId.isBlank()) {
            stateStore.markOpenAirspaceBreach(primaryFlightId.trim());
        } else if (primaryFlightId != null && !primaryFlightId.isBlank()
                && secondaryFlightId != null && !secondaryFlightId.isBlank()) {
            stateStore.markActivePairFlight(primaryFlightId.trim());
            stateStore.markActivePairFlight(secondaryFlightId.trim());
        }
    }

    public void registerResolutionGraceWindow(String primaryFlightId, String secondaryFlightId, long durationSeconds) {
        if (primaryFlightId == null || primaryFlightId.isBlank()
                || secondaryFlightId == null || secondaryFlightId.isBlank()) {
            return;
        }
        stateStore.registerResolutionGraceWindow(
                separationEvaluator.canonicalPairKey(primaryFlightId, secondaryFlightId), durationSeconds);
        stateStore.invalidateActivePairPartners(primaryFlightId.trim());
        stateStore.invalidateActivePairPartners(secondaryFlightId.trim());
    }

    @Scheduled(fixedDelay = 60_000L)
    public void scheduledCacheMaintenance() {
        if (!stateStore.isPairConflictCacheInitialized()) {
            hydrateActiveConflictSets();
        }
        stateStore.pruneStaleState(activeFlightSnapshotProvider.currentCachedFlightIds(),
                thresholdsProperties.toSeparationThresholds());
    }

    public void evaluateLiveTelemetry(TelemetryBriefVm incoming) {
        if (incoming == null || incoming.latitude() == null || incoming.longitude() == null
                || incoming.effectiveAltitudeM() == null || incoming.flightId() == null) {
            return;
        }
        SeparationThresholds thresholds = thresholdsProperties.toSeparationThresholds();
        stateStore.cacheLatestTelemetry(incoming.flightId(), incoming, thresholds);

        CachedActiveFlights activeSnapshot = activeFlightSnapshotProvider.getCachedSnapshot();
        List<FlightBriefVm> activeFlights = activeSnapshot.flights();
        Map<String, FlightBriefVm> activeFlightsById = activeSnapshot.activeFlightsById();
        FlightBriefVm currentFlight = activeFlightsById.get(incoming.flightId());

        airspaceBreachUseCase.evaluateLiveAirspace(incoming, currentFlight);

        Set<String> activePartnerFlightIds = Collections.emptySet();
        Set<String> nonAcasPartnerFlightIds = Collections.emptySet();
        if (activeFlights.size() > 1) {
            boolean hasActive = stateStore.hasActivePairFlight(incoming.flightId());
            ActivePairPartners cached = hasActive ? stateStore.getCachedActivePairPartners(incoming.flightId()) : null;
            if (cached != null) {
                activePartnerFlightIds = cached.activePartnerFlightIds();
                nonAcasPartnerFlightIds = cached.nonAcasPartnerFlightIds();
            } else if (!stateStore.isPairConflictCacheInitialized() || hasActive) {
                List<Conflict> activePairs = conflictRepository.findActivePairConflictsForFlight(incoming.flightId(), ACTIVE_STATUSES);
                if (activePairs != null && !activePairs.isEmpty()) {
                    stateStore.markActivePairFlight(incoming.flightId());
                    activePartnerFlightIds = new HashSet<>();
                    nonAcasPartnerFlightIds = new HashSet<>();
                    for (Conflict c : activePairs) {
                        String partnerId = incoming.flightId().equals(c.getPrimaryFlightId()) ? c.getSecondaryFlightId()
                                : (incoming.flightId().equals(c.getSecondaryFlightId()) ? c.getPrimaryFlightId() : null);
                        if (partnerId != null) {
                            activePartnerFlightIds.add(partnerId);
                            stateStore.markActivePairFlight(partnerId);
                            if (!pairResolutionHandler.isAlreadyAcasResolving(c)) nonAcasPartnerFlightIds.add(partnerId);
                        }
                    }
                    stateStore.cacheActivePairPartners(incoming.flightId(), new ActivePairPartners(
                            Set.copyOf(activePartnerFlightIds), Set.copyOf(nonAcasPartnerFlightIds)));
                } else {
                    stateStore.clearActivePairFlight(incoming.flightId());
                }
            }
        }

        TelemetrySample incomingSample = domainAdapter.toTelemetrySample(incoming);
        boolean incomingGroundOrPad = separationEvaluator.isGroundOrTerminalPadPhase(incomingSample);
        Set<String> candidateFlightIds = stateStore.collectSpatialCandidates(
                incoming.latitude(), incoming.longitude(), incoming.flightId(),
                activePartnerFlightIds, activeFlights, thresholds);

        for (String otherFlightId : candidateFlightIds) {
            FlightBriefVm otherFlight = activeFlightsById.get(otherFlightId);
            if (otherFlight == null || otherFlight.id().equals(incoming.flightId())) continue;
            if (incomingGroundOrPad && !activePartnerFlightIds.contains(otherFlight.id())) continue;

            TelemetryBriefVm otherTelemetry = getCachedOrFetchTelemetry(otherFlight.id(), thresholds);
            if (otherTelemetry == null || otherTelemetry.latitude() == null
                    || otherTelemetry.longitude() == null || otherTelemetry.effectiveAltitudeM() == null) {
                continue;
            }
            TelemetrySample otherSample = domainAdapter.toTelemetrySample(otherTelemetry);
            if (incomingGroundOrPad || separationEvaluator.isGroundOrTerminalPadPhase(otherSample)) {
                if (activePartnerFlightIds.contains(otherFlight.id())) {
                    pairResolutionHandler.autoResolvePairConflictsLive(incoming.flightId(), otherFlight.id(),
                            activeFlights, "Flight entered ground or terminal pad phase", true, thresholds);
                }
                continue;
            }
            evaluateLivePair(incoming, incomingSample, currentFlight, otherFlight, otherTelemetry, otherSample,
                    activeFlights, activePartnerFlightIds, nonAcasPartnerFlightIds, thresholds);
        }
    }

    private void evaluateLivePair(
            TelemetryBriefVm incoming, TelemetrySample incomingSample, FlightBriefVm currentFlight,
            FlightBriefVm otherFlight, TelemetryBriefVm otherTelemetry, TelemetrySample otherSample,
            List<FlightBriefVm> activeFlights, Set<String> activePartners, Set<String> nonAcasPartners,
            SeparationThresholds thresholds) {
        PairSeparationAssessment assessment = separationEvaluator.assessPair(incomingSample, otherSample, thresholds);
        String pairKey = separationEvaluator.canonicalPairKey(incoming.flightId(), otherFlight.id());

        if (assessment.activeViolation()) {
            stateStore.markPairLastConflict(pairKey, clock.instant());
            int hits = pairPersistenceHandler.recordPersistenceSample(pairKey, incoming.flightId(), incomingSample,
                    otherFlight.id(), otherSample, incoming.flightId(), true, thresholds);
            FlightBriefVm primaryBrief = currentFlight != null
                    ? currentFlight : new FlightBriefVm(incoming.flightId(), incoming.flightId(), incoming.droneId(), null);
            SeraPriorityPolicy.Decision sera = seraPriorityPolicy.evaluate(
                    seraPriorityPolicy.participant(domainAdapter.toFlightCandidate(primaryBrief), incomingSample, false),
                    seraPriorityPolicy.participant(domainAdapter.toFlightCandidate(otherFlight), otherSample, false));
            ConflictType conflictType = sera.encounterGeometry() != EncounterGeometry.UNKNOWN
                    ? seraPriorityPolicy.toConflictType(sera.encounterGeometry())
                    : separationEvaluator.determineConflictType(incoming.heading(), otherTelemetry.heading());
            String primaryLabel = labelOf(currentFlight, incoming.flightId());
            String secondaryLabel = labelOf(otherFlight, otherFlight.id());
            String primaryDroneId = incoming.droneId() != null && !incoming.droneId().isBlank()
                    ? incoming.droneId() : (currentFlight != null ? currentFlight.droneId() : null);
            String secondaryDroneId = otherFlight.droneId() != null && !otherFlight.droneId().isBlank()
                    ? otherFlight.droneId() : otherTelemetry.droneId();
            AcasVerticalPlan acasPlan = assessment.imminentAcasRa()
                    ? separationEvaluator.computeCoordinatedVerticalPlan(
                            incoming.flightId(), primaryLabel, primaryDroneId, incomingSample.effectiveAltitudeM(),
                            otherFlight.id(), secondaryLabel, secondaryDroneId, otherSample.effectiveAltitudeM(),
                            sera, assessment.cpa(), thresholds.criticalVerticalM())
                    : null;

            PairEvaluationOutcome outcome = pairPersistenceHandler.persistLivePairViolation(
                    incoming, currentFlight, otherFlight, otherTelemetry, pairKey, hits, assessment,
                    sera, conflictType, primaryLabel, secondaryLabel, acasPlan, thresholds);
            if (outcome != null && outcome.conflictId() != null) {
                stateStore.markActivePairFlight(incoming.flightId());
                stateStore.markActivePairFlight(otherFlight.id());
                if (outcome.shouldExecuteAcas() && acasPlan != null) {
                    sideEffectDispatcher.dispatchAcasAvoidanceCommands(outcome.conflictId(), acasPlan);
                }
                if (outcome.shouldAlert()) {
                    sideEffectDispatcher.dispatchPairProximityAlert(primaryDroneId, incoming.flightId(),
                            outcome.conflictId(), secondaryLabel, assessment.severity(), assessment.separationLoss(),
                            assessment.distHorizM(), assessment.cpa(), thresholds.horizontalThresholdM());
                }
                if (outcome.shouldTriggerEmergency()) {
                    sideEffectDispatcher.triggerPairNmacAudit(primaryDroneId, incoming.flightId(), primaryLabel,
                            secondaryDroneId, otherFlight.id(), secondaryLabel, outcome.conflictId(), acasPlan,
                            incoming.latitude(), incoming.longitude(), incomingSample.effectiveAltitudeM(),
                            otherTelemetry.latitude(), otherTelemetry.longitude(), otherSample.effectiveAltitudeM(),
                            assessment.distHorizM(), assessment.distVertM());
                }
                logOutcome(outcome, conflictType, assessment, primaryLabel, secondaryLabel);
            }
            return;
        }

        pairPersistenceHandler.recordPersistenceSample(pairKey, incoming.flightId(), incomingSample,
                otherFlight.id(), otherSample, incoming.flightId(), false, thresholds);
        if (activePartners.contains(otherFlight.id())
                && (assessment.horizontallyClear()
                        || (assessment.verticallyClear() && nonAcasPartners.contains(otherFlight.id())))) {
            pairResolutionHandler.autoResolvePairConflictsLive(incoming.flightId(), otherFlight.id(),
                    activeFlights, "Flights cleared safe separation buffer", assessment.horizontallyClear(), thresholds);
        }
    }

    private TelemetryBriefVm getCachedOrFetchTelemetry(String flightId, SeparationThresholds thresholds) {
        TelemetryBriefVm cached = stateStore.getCachedTelemetry(flightId);
        if (cached != null) return cached;
        TelemetryBriefVm fetched = telemetryClient.getLatestTelemetry(flightId);
        if (fetched != null) {
            stateStore.cacheLatestTelemetry(flightId, fetched, thresholds);
        }
        return fetched;
    }

    private static String labelOf(FlightBriefVm flight, String fallbackId) {
        return flight != null && flight.flightNumber() != null && !flight.flightNumber().isBlank()
                ? flight.flightNumber() : fallbackId;
    }

    private static void logOutcome(
            PairEvaluationOutcome o, ConflictType type, PairSeparationAssessment a, String pLabel, String sLabel) {
        if (o.newlyCreated()) {
            log.warn("LIVE CONFLICT DETECTED: [{} - {}] Between Flight {} and Flight {} - Dist: {}m, Vert: {}m",
                    type.getValue(), a.severity().getValue(), pLabel, sLabel, Math.round(a.distHorizM()), Math.round(a.distVertM()));
        } else if (o.shouldAlert() || o.shouldTriggerEmergency() || o.shouldExecuteAcas()) {
            log.warn("LIVE CONFLICT ESCALATED: [{} - {}] Conflict {} Between Flight {} and Flight {} - Dist: {}m, Vert: {}m",
                    type.getValue(), a.severity().getValue(), o.conflictId(), pLabel, sLabel, Math.round(a.distHorizM()), Math.round(a.distVertM()));
        }
    }
}
