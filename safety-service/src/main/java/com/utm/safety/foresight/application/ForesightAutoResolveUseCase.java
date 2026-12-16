package com.utm.safety.foresight.application;

import com.utm.safety.foresight.api.viewmodel.AutoResolutionEventVm;
import com.utm.safety.foresight.api.viewmodel.DirectorAdviceVm;
import com.utm.safety.foresight.api.viewmodel.DirectorOptionVm;
import com.utm.safety.foresight.api.viewmodel.ForesightApplyPostVm;
import com.utm.safety.foresight.api.viewmodel.ForesightAutoConfigVm;
import com.utm.safety.foresight.api.viewmodel.ForesightTimelineVm;
import com.utm.safety.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.safety.foresight.api.viewmodel.ResolutionManeuverVm;
import com.utm.safety.foresight.application.ForesightAirspaceSafetyAdapter.ResolvedZones;
import com.utm.safety.foresight.application.ForesightCachedIntentVerifier.VerifiedCachedSelection;
import com.utm.safety.foresight.application.ForesightPredictionUseCase.PredictionWithKinematics;
import com.utm.safety.foresight.application.port.ForesightStateStore;
import com.utm.safety.foresight.domain.CandidateDeltaEvaluator;
import com.utm.safety.foresight.domain.ForesightRiskScorer;
import com.utm.safety.foresight.domain.TacticalDeconflictionSolver;
import com.utm.safety.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.safety.foresight.domain.model.ForesightConstants;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AutoResolutionRecord;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.safety.foresight.domain.model.ForesightGeoMath;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Slf4j
public class ForesightAutoResolveUseCase {

    private final ForesightInteropPort interopClient;
    private final ForesightStateStore stateStore;
    private final ForesightStateGatherer stateGatherer;
    private final ForesightPredictionUseCase predictionUseCase;
    private final ForesightAdviceUseCase adviceUseCase;
    private final ForesightManeuverExecutionUseCase executionUseCase;
    private final ForesightResumeTimerCoordinator timerCoordinator;
    private final ForesightCachedIntentVerifier cachedIntentVerifier;
    private final TacticalDeconflictionSolver solver;
    private final CandidateDeltaEvaluator deltaEvaluator;
    private final ForesightAirspaceSafetyAdapter safetyAdapter;
    private final Clock clock;
    private final AtomicBoolean autoTickInProgress = new AtomicBoolean(false);
    private final AtomicLong policyEpoch = new AtomicLong(0L);

    public ForesightAutoResolveUseCase(
            ForesightInteropPort interopClient,
            ForesightStateStore stateStore,
            ForesightStateGatherer stateGatherer,
            ForesightPredictionUseCase predictionUseCase,
            ForesightAdviceUseCase adviceUseCase,
            ForesightManeuverExecutionUseCase executionUseCase,
            ForesightResumeTimerCoordinator timerCoordinator,
            ForesightCachedIntentVerifier cachedIntentVerifier,
            TacticalDeconflictionSolver solver,
            CandidateDeltaEvaluator deltaEvaluator,
            ForesightAirspaceSafetyAdapter safetyAdapter,
            Clock clock) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.stateGatherer = stateGatherer;
        this.predictionUseCase = predictionUseCase;
        this.adviceUseCase = adviceUseCase;
        this.executionUseCase = executionUseCase;
        this.timerCoordinator = timerCoordinator;
        this.cachedIntentVerifier = cachedIntentVerifier;
        this.solver = solver;
        this.deltaEvaluator = deltaEvaluator;
        this.safetyAdapter = safetyAdapter;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public ForesightAutoConfigVm setAutoResolveEnabled(boolean enabled) {
        predictionUseCase.setAutoResolveFlag(enabled);
        if (!enabled) {
            policyEpoch.incrementAndGet();
        }
        return new ForesightAutoConfigVm(
                enabled,
                ForesightConstants.AUTO_ACTIVATION_TCPA_SEC - ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC,
                ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC);
    }

    public boolean isAutoResolveEnabled() {
        return predictionUseCase.isAutoResolveEnabled();
    }

    public void incrementPolicyEpoch() {
        policyEpoch.incrementAndGet();
    }

    public AutoResolutionEventVm getLastAutoResolution() {
        return predictionUseCase.activeLastAutoResolution();
    }

    public void evaluateAutoDeconflictionTick() {
        if (!isAutoResolveEnabled() || !autoTickInProgress.compareAndSet(false, true)) {
            return;
        }
        final long epoch = policyEpoch.get();
        try {
            List<AgentState> states = new ArrayList<>(stateGatherer.gatherNowState(true));
            if (!isAutoResolveEnabled() || policyEpoch.get() != epoch || states.size() < 2) {
                return;
            }
            List<MetarReportClientVm> tickMetar = interopClient.getMetarReports();
            List<WindObservation> tickWinds = ForesightVmMapper.toDomainWinds(tickMetar);
            PredictionWithKinematics prediction = predictionUseCase.predictForAutoResolve(
                    states, ForesightConstants.AUTO_MONITOR_HORIZON_SEC, 10, tickWinds);
            ForesightTimelineVm timeline = prediction.timeline();
            long nowMs = clock.millis();
            stateStore.evictExpiredCooldowns(nowMs, ForesightConstants.AUTO_RESOLVE_COOLDOWN_MS);
            stateStore.evictExpiredAiIntents(nowMs, ForesightConstants.AI_INTENT_CACHE_TTL_MS);

            List<PredictedConflictVm> dueConflicts = timeline.predictedConflicts().stream()
                    .filter(pc -> pc.autoResolveInSec() != null && pc.autoResolveInSec() <= 0)
                    .sorted(Comparator.comparingInt(PredictedConflictVm::timeToConflictSec)
                            .thenComparingInt(PredictedConflictVm::minSeparationM))
                    .toList();
            if (dueConflicts.isEmpty()) {
                return;
            }

            Set<String> dispatchedObjectsInTick = new HashSet<>();
            ResolvedZones tickResolvedZones = null;
            List<RestrictedZone> tickDomainZones = null;
            BaselineTrajectoryCache tickBaseline = null;
            int maxDueTcpa = dueConflicts.stream().mapToInt(PredictedConflictVm::timeToConflictSec).max().orElse(0);
            int sharedBaselineHorizon = Math.min(600, Math.max(240, maxDueTcpa + 240));

            for (int i = 0; i < dueConflicts.size(); i++) {
                PredictedConflictVm conflict = dueConflicts.get(i);
                if (stateStore.isConflictInCooldown(conflict.id(), nowMs, ForesightConstants.AUTO_RESOLVE_COOLDOWN_MS)) {
                    continue;
                }
                String pId = conflict.primary() != null ? conflict.primary().id() : null;
                String sId = conflict.secondary() != null ? conflict.secondary().id() : null;
                if ((pId != null && dispatchedObjectsInTick.contains(pId))
                        || (sId != null && dispatchedObjectsInTick.contains(sId))) {
                    continue;
                }
                boolean pFree = pId != null && !ForesightGeoMath.isMannedObject(pId)
                        && stateStore.getManeuverOverride(pId) == null;
                boolean sFree = sId != null && !ForesightGeoMath.isMannedObject(sId)
                        && stateStore.getManeuverOverride(sId) == null;
                if (!pFree && !sFree) {
                    continue;
                }

                if (tickResolvedZones == null) {
                    tickResolvedZones = safetyAdapter.resolveActiveZones(interopClient, null);
                    tickDomainZones = tickResolvedZones.zones();
                }
                VerifiedCachedSelection cachedSel = cachedIntentVerifier.verify(
                        conflict, pId, sId, states, tickBaseline, tickWinds, tickDomainZones,
                        dispatchedObjectsInTick, nowMs, tickResolvedZones.checker());

                DirectorOptionVm chosen = cachedSel != null ? cachedSel.option() : null;
                BypassSelection chosenBypass = cachedSel != null ? cachedSel.bypass() : null;
                String reason = cachedSel != null ? "cached_ai_intent" : "hard_tcpa_floor";

                if (chosen == null) {
                    if (tickBaseline == null) {
                        tickBaseline = deltaEvaluator.buildBaselineFromProjection(
                                states, sharedBaselineHorizon, 5, tickWinds, prediction.kinematics());
                    }
                    Set<String> lockedIds = new HashSet<>(stateStore.getAllManeuverOverrides().keySet());
                    lockedIds.addAll(dispatchedObjectsInTick);
                    AtomicReference<BypassSelection> lateralBypassOut = new AtomicReference<>();
                    DirectorAdviceVm advice = adviceUseCase.adviseWithResolvedZones(
                            conflict, states, false, lockedIds, tickBaseline, tickMetar, null,
                            tickResolvedZones, lateralBypassOut);
                    if (!isAutoResolveEnabled() || policyEpoch.get() != epoch) {
                        return;
                    }
                    chosen = pickPreferredAutoOption(advice);
                    if (chosen != null && "lateral".equalsIgnoreCase(chosen.kind())) {
                        chosenBypass = lateralBypassOut.get();
                    }
                }
                if (chosen == null || chosen.objectId() == null) {
                    continue;
                }

                ResolutionManeuverVm applied = new ResolutionManeuverVm(
                        chosen.objectId(), chosen.kind(), chosen.delaySec(),
                        chosen.altitudeDeltaM(), chosen.lateralOffsetM(), chosen.targetSpeedMps());
                executionUseCase.executeResolutionManeuver(
                        new ForesightApplyPostVm(applied, conflict.id(), 300, 10),
                        false, states, conflict.location(), chosenBypass);
                if (policyEpoch.get() != epoch) {
                    return;
                }

                stateStore.markConflictCooldown(conflict.id(), clock.millis());
                dispatchedObjectsInTick.add(chosen.objectId());
                if (i + 1 < dueConflicts.size()) {
                    int movedIdx = tickBaseline != null
                            ? tickBaseline.indexOf(chosen.objectId())
                            : ForesightGeoMath.findStateIndexById(states, chosen.objectId());
                    if (movedIdx >= 0 && movedIdx < states.size()) {
                        Map<String, BypassSelection> bypassMap = chosenBypass != null
                                ? Map.of(chosen.objectId(), chosenBypass) : Map.of();
                        Integer immediateCpa = "altitude".equalsIgnoreCase(chosen.kind()) ? 0 : null;
                        AgentState updated = solver.applyInitialManeuver(
                                states.get(movedIdx), List.of(ForesightVmMapper.toDomainManeuver(applied)), states,
                                sharedBaselineHorizon, bypassMap, immediateCpa, tickDomainZones, tickResolvedZones.checker());
                        states.set(movedIdx, updated);
                        if (tickBaseline != null) tickBaseline.updateAgent(movedIdx, updated);
                    } else {
                        states = new ArrayList<>(stateGatherer.gatherNowState(true));
                        tickBaseline = null;
                    }
                }

                String targetLabel = resolveConflictObjectLabel(conflict, chosen.objectId());
                stateStore.setLastAutoResolution(new AutoResolutionRecord(
                        UUID.randomUUID().toString(), conflict.id(), Instant.now(clock).toString(),
                        reason, chosen.kind(), chosen.label(), targetLabel));
                if (timerCoordinator.isWallClockSchedulingEnabled()) {
                    log.info("Auto-ATC executed {} maneuver '{}' on {} for predicted conflict {} (reason={})",
                            chosen.kind(), chosen.label(), targetLabel, conflict.id(), reason);
                } else {
                    log.debug("Auto-ATC executed {} maneuver '{}' on {} for predicted conflict {} (reason={})",
                            chosen.kind(), chosen.label(), targetLabel, conflict.id(), reason);
                }
            }
        } catch (Exception ex) {
            log.warn("Auto-ATC watchdog evaluation tick encountered an error: {}", ex.getMessage());
        } finally {
            autoTickInProgress.set(false);
        }
    }

    private static DirectorOptionVm pickPreferredAutoOption(DirectorAdviceVm advice) {
        if (advice == null || advice.options() == null || advice.options().isEmpty()) return null;
        List<ManeuverOption> domainOpts = advice.options().stream().map(ForesightVmMapper::toDomainOption).toList();
        ManeuverOption picked = ForesightRiskScorer.pickPreferredAutoOption(domainOpts, advice.recommendedIndex());
        if (picked == null) return null;
        for (DirectorOptionVm vm : advice.options()) {
            if (vm.kind().equals(picked.kind()) && String.valueOf(vm.objectId()).equals(String.valueOf(picked.objectId()))) {
                return vm;
            }
        }
        return advice.options().getFirst();
    }

    private static String resolveConflictObjectLabel(PredictedConflictVm conflict, String objectId) {
        if (conflict.primary() != null && objectId.equals(conflict.primary().id())) return conflict.primary().label();
        if (conflict.secondary() != null && objectId.equals(conflict.secondary().id())) return conflict.secondary().label();
        return objectId;
    }
}
