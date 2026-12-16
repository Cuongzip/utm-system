package com.utm.safety.foresight.application;

import com.utm.starter.utils.LocaleUtils;
import com.utm.contracts.viewmodel.common.LocalizedMessageVm;
import com.utm.safety.foresight.api.viewmodel.DirectorAdviceVm;
import com.utm.safety.foresight.api.viewmodel.DirectorOptionVm;
import com.utm.safety.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.safety.foresight.application.port.ForesightStateStore;
import com.utm.safety.foresight.application.ForesightAirspaceSafetyAdapter.ResolvedZones;
import com.utm.safety.foresight.domain.CandidateDeltaEvaluator;
import com.utm.safety.foresight.domain.LateralBypassPlanner.AirspacePathSafetyChecker;
import com.utm.safety.foresight.domain.DynamicUncertaintyModel;
import com.utm.safety.foresight.domain.ForesightRiskScorer;
import com.utm.safety.foresight.domain.ForesightRiskScorer.TargetSelection;
import com.utm.safety.foresight.domain.MultiObjectiveCostEvaluator;
import com.utm.safety.foresight.domain.MultiObjectiveCostEvaluator.WeightProfile;
import com.utm.safety.foresight.domain.TacticalDeconflictionSolver;
import com.utm.safety.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CachedAiIntent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.VerifiedCandidate;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.safety.foresight.domain.model.ForesightGeoMath;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ForesightAdviceUseCase {

    private final ForesightInteropPort interopClient;
    private final ForesightStateStore stateStore;
    private final ForesightStateGatherer stateGatherer;
    private final DynamicUncertaintyModel uncertaintyModel;
    private final MultiObjectiveCostEvaluator costEvaluator;
    private final CandidateDeltaEvaluator deltaEvaluator;
    private final TacticalDeconflictionSolver solver;
    private final ForesightRiskScorer riskScorer;
    private final ForesightLlmAdvisor llmAdvisor;
    private final ForesightAirspaceSafetyAdapter safetyAdapter;
    private final Clock clock;

    public ForesightAdviceUseCase(
            ForesightInteropPort interopClient,
            ForesightStateStore stateStore,
            ForesightStateGatherer stateGatherer,
            DynamicUncertaintyModel uncertaintyModel,
            MultiObjectiveCostEvaluator costEvaluator,
            CandidateDeltaEvaluator deltaEvaluator,
            TacticalDeconflictionSolver solver,
            ForesightRiskScorer riskScorer,
            ForesightLlmAdvisor llmAdvisor,
            ForesightAirspaceSafetyAdapter safetyAdapter,
            Clock clock) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.stateGatherer = stateGatherer;
        this.uncertaintyModel = uncertaintyModel;
        this.costEvaluator = costEvaluator;
        this.deltaEvaluator = deltaEvaluator;
        this.solver = solver;
        this.riskScorer = riskScorer;
        this.llmAdvisor = llmAdvisor;
        this.safetyAdapter = safetyAdapter;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public DirectorAdviceVm advise(PredictedConflictVm conflict) {
        return advise(conflict, stateGatherer.gatherNowState(), true, Set.of(), null, null, null, null);
    }

    public DirectorAdviceVm advise(
            PredictedConflictVm conflict,
            List<AgentState> liveStates,
            boolean allowLlm,
            Set<String> lockedObjectIds,
            BaselineTrajectoryCache sharedBaseline,
            List<MetarReportClientVm> prefetchedMetars,
            List<AirspaceZoneClientVm> prefetchedZones,
            AtomicReference<BypassSelection> lateralBypassOut) {
        return adviseWithResolvedZones(
                conflict, liveStates, allowLlm, lockedObjectIds, sharedBaseline,
                prefetchedMetars, prefetchedZones, null, lateralBypassOut);
    }

    DirectorAdviceVm adviseWithResolvedZones(
            PredictedConflictVm conflict,
            List<AgentState> liveStates,
            boolean allowLlm,
            Set<String> lockedObjectIds,
            BaselineTrajectoryCache sharedBaseline,
            List<MetarReportClientVm> prefetchedMetars,
            List<AirspaceZoneClientVm> prefetchedZones,
            ResolvedZones prefetchedResolvedZones,
            AtomicReference<BypassSelection> lateralBypassOut) {
        boolean vi = LocaleUtils.isVietnamese();
        if (conflict == null || conflict.location() == null
                || conflict.primary() == null || conflict.secondary() == null) {
            String summary = "No valid predicted conflict was provided.";
            String cause = "The request did not include a conflict to assess.";
            return new DirectorAdviceVm(
                    summary, cause, List.of(), 0, "deterministic",
                    new LocalizedMessageVm("FORESIGHT_NO_CONFLICT_SUMMARY", summary),
                    new LocalizedMessageVm("FORESIGHT_NO_CONFLICT_CAUSE", cause));
        }

        ConflictSummary domainConflict = ForesightVmMapper.toDomainConflict(conflict);
        String primaryId = domainConflict.primaryId();
        String secondaryId = domainConflict.secondaryId();
        AgentState sPrimary = ForesightGeoMath.findStateById(liveStates, primaryId);
        AgentState sSecondary = ForesightGeoMath.findStateById(liveStates, secondaryId);

        TargetSelection selection = riskScorer.selectTargetAndSera(
                primaryId, secondaryId, sPrimary, sSecondary, lockedObjectIds);
        String chosenTargetId = selection.chosenTargetId();
        AgentState targetState = ForesightGeoMath.findStateById(liveStates, chosenTargetId);
        AgentState partnerState = ForesightGeoMath.findStateById(
                liveStates, chosenTargetId.equals(primaryId) ? secondaryId : primaryId);
        boolean hasLiveStates = targetState != null && partnerState != null;

        List<WindObservation> windObs = ForesightVmMapper.toDomainWinds(
                prefetchedMetars != null ? prefetchedMetars : interopClient.getMetarReports());
        ResolvedZones resolvedZones = prefetchedResolvedZones != null
                ? prefetchedResolvedZones
                : safetyAdapter.resolveActiveZones(interopClient, prefetchedZones);
        List<RestrictedZone> activeZones = resolvedZones.zones();
        AirspacePathSafetyChecker airspaceChecker = resolvedZones.checker();
        double windMs = uncertaintyModel.effectiveWindSpeedMs(
                conflict.location().lat(), conflict.location().lon(), windObs);
        double horizThresholdM = uncertaintyModel.horizontalThresholdM(conflict.timeToConflictSec(), windMs);
        double vertThresholdM = uncertaintyModel.verticalThresholdM(conflict.timeToConflictSec());

        WeightProfile profile = targetState != null
                ? costEvaluator.resolveProfile(targetState.flightType(), targetState.batteryPercentage())
                : WeightProfile.BALANCED;
        int baselineHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + 240));
        BaselineTrajectoryCache baseline = !hasLiveStates ? null
                : (sharedBaseline != null && sharedBaseline.steps * sharedBaseline.stepSec >= baselineHorizonSec
                        ? sharedBaseline
                        : deltaEvaluator.buildBaselineTrajectoryCache(liveStates, baselineHorizonSec, 5, windObs));
        Map<String, Integer> cpaCache = new HashMap<>(4);

        List<VerifiedCandidate> candidates = List.of(
                solver.buildVerifiedHoldCandidate(domainConflict, baseline, hasLiveStates, targetState,
                        primaryId, secondaryId, chosenTargetId, horizThresholdM, vertThresholdM, profile),
                solver.buildVerifiedAltitudeCandidate(domainConflict, baseline, cpaCache, hasLiveStates,
                        targetState, partnerState, primaryId, secondaryId, chosenTargetId, horizThresholdM, vertThresholdM, profile),
                solver.buildVerifiedLateralCandidate(domainConflict, liveStates, baseline, hasLiveStates,
                        targetState, primaryId, secondaryId, chosenTargetId, horizThresholdM, vertThresholdM, profile,
                        activeZones, airspaceChecker, lateralBypassOut),
                solver.buildVerifiedSpeedCandidate(domainConflict, liveStates, baseline, cpaCache, hasLiveStates,
                        targetState, primaryId, secondaryId, chosenTargetId, selection.speedPartnerTargetId(),
                        horizThresholdM, vertThresholdM, profile));

        List<DirectorOptionVm> verifiedOptions = candidates.stream()
                .map(c -> ForesightVmMapper.toVmOption(c.option())).toList();
        int defaultRecIdx = riskScorer.selectLowestCostCandidateIndex(candidates);
        LocalizedMessageVm defaultSummaryMsg = ForesightVmMapper.toVmLocalized(
                riskScorer.buildDeterministicSummary(domainConflict, windMs, horizThresholdM));
        LocalizedMessageVm defaultCauseMsg = ForesightVmMapper.toVmLocalized(
                riskScorer.describeConvergenceCause(targetState, partnerState));
        String seraGeometryName = selection.sera().encounterGeometry().name().toLowerCase(Locale.ROOT);
        String seraRule = selection.sera().rightOfWayRule();
        String fingerprint = ForesightRiskScorer.computeConflictFingerprint(
                sPrimary, sSecondary, conflict.timeToConflictSec());

        if (allowLlm && llmAdvisor.isEnabled()) {
            DirectorAdviceVm aiAdvice = llmAdvisor.refineAdviceWithLlm(
                    conflict, candidates, verifiedOptions, defaultRecIdx, windMs, horizThresholdM,
                    defaultSummaryMsg, defaultCauseMsg, vi, seraGeometryName, chosenTargetId, seraRule);
            if (aiAdvice != null) {
                cacheAiIntentIfValid(conflict.id(), aiAdvice, fingerprint);
                return aiAdvice;
            }
        }

        int resolvedRecIdx = allowLlm
                ? defaultRecIdx
                : resolveCachedOrDefaultIndex(conflict.id(), fingerprint, conflict.timeToConflictSec(), candidates, defaultRecIdx);

        return new DirectorAdviceVm(
                defaultSummaryMsg.defaultMessage(), defaultCauseMsg.defaultMessage(),
                verifiedOptions, resolvedRecIdx, "deterministic", defaultSummaryMsg, defaultCauseMsg,
                seraGeometryName, chosenTargetId, seraRule);
    }

    private void cacheAiIntentIfValid(String conflictId, DirectorAdviceVm aiAdvice, String fingerprint) {
        if (conflictId == null || conflictId.isBlank()
                || aiAdvice.recommendedIndex() < 0 || aiAdvice.recommendedIndex() >= aiAdvice.options().size()) {
            return;
        }
        DirectorOptionVm recOpt = aiAdvice.options().get(aiAdvice.recommendedIndex());
        String recKind = recOpt != null ? recOpt.kind() : null;
        if (recKind != null && !recKind.isBlank()) {
            stateStore.putCachedAiIntent(conflictId, new CachedAiIntent(
                    recKind.trim().toLowerCase(Locale.ROOT),
                    ForesightVmMapper.toDomainOption(recOpt),
                    clock.millis(), fingerprint));
        }
    }

    private int resolveCachedOrDefaultIndex(
            String conflictId, String fingerprint, int tcpaSec, List<VerifiedCandidate> candidates, int fallbackIdx) {
        if (conflictId == null || conflictId.isBlank()) return fallbackIdx;
        CachedAiIntent cached = stateStore.getCachedAiIntent(conflictId);
        if (cached == null) return fallbackIdx;
        int resolved = riskScorer.resolveAutoRecommendedIndex(
                cached, fingerprint, tcpaSec, clock.millis(), candidates, fallbackIdx);
        if (resolved < 0) {
            stateStore.removeCachedAiIntent(conflictId, cached);
            return fallbackIdx;
        }
        return resolved;
    }
}
