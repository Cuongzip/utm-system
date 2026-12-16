package com.utm.safety.foresight.application;

import com.utm.safety.foresight.api.viewmodel.DirectorOptionVm;
import com.utm.safety.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.safety.foresight.application.port.ForesightStateStore;
import com.utm.safety.foresight.domain.CandidateDeltaEvaluator;
import com.utm.safety.foresight.domain.ForesightRiskScorer;
import com.utm.safety.foresight.domain.LateralBypassPlanner;
import com.utm.safety.foresight.domain.LateralBypassPlanner.AirspacePathSafetyChecker;
import com.utm.safety.foresight.domain.TacticalDeconflictionSolver;
import com.utm.safety.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.safety.foresight.domain.model.ForesightConstants;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CachedAiIntent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CandidateDeltaResult;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ManeuverRequest;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.safety.foresight.domain.model.ForesightGeoMath;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class ForesightCachedIntentVerifier {

    private final ForesightStateStore stateStore;
    private final TacticalDeconflictionSolver solver;
    private final CandidateDeltaEvaluator deltaEvaluator;
    private final LateralBypassPlanner bypassPlanner;
    private final ForesightAirspaceSafetyAdapter safetyAdapter;

    public ForesightCachedIntentVerifier(
            ForesightStateStore stateStore,
            TacticalDeconflictionSolver solver,
            CandidateDeltaEvaluator deltaEvaluator,
            LateralBypassPlanner bypassPlanner,
            ForesightAirspaceSafetyAdapter safetyAdapter) {
        this.stateStore = stateStore;
        this.solver = solver;
        this.deltaEvaluator = deltaEvaluator;
        this.bypassPlanner = bypassPlanner;
        this.safetyAdapter = safetyAdapter;
    }

    public record VerifiedCachedSelection(DirectorOptionVm option, BypassSelection bypass) {
    }

    public VerifiedCachedSelection verify(
            PredictedConflictVm conflict,
            String primaryId,
            String secondaryId,
            List<AgentState> states,
            BaselineTrajectoryCache tickBaseline,
            List<WindObservation> tickWinds,
            List<RestrictedZone> tickZones,
            Set<String> dispatchedInTick,
            long nowMs) {
        return verify(conflict, primaryId, secondaryId, states, tickBaseline, tickWinds, tickZones,
                dispatchedInTick, nowMs, safetyAdapter);
    }

    VerifiedCachedSelection verify(
            PredictedConflictVm conflict,
            String primaryId,
            String secondaryId,
            List<AgentState> states,
            BaselineTrajectoryCache tickBaseline,
            List<WindObservation> tickWinds,
            List<RestrictedZone> tickZones,
            Set<String> dispatchedInTick,
            long nowMs,
            AirspacePathSafetyChecker checkerOverride) {
        AirspacePathSafetyChecker checker = checkerOverride != null ? checkerOverride : safetyAdapter;
        CachedAiIntent cached = conflict.id() != null ? stateStore.getCachedAiIntent(conflict.id()) : null;
        if (cached == null) {
            return null;
        }
        AgentState sP = ForesightGeoMath.findStateById(states, primaryId);
        AgentState sS = ForesightGeoMath.findStateById(states, secondaryId);
        String liveFp = ForesightRiskScorer.computeConflictFingerprint(sP, sS, conflict.timeToConflictSec());
        boolean expired = nowMs - cached.cachedAtMs() > ForesightConstants.AI_INTENT_CACHE_TTL_MS;
        boolean fpMismatch = cached.fingerprint() != null && !cached.fingerprint().equals(liveFp);
        boolean speedTooLate = cached.option() != null
                && "speed".equalsIgnoreCase(cached.option().kind())
                && conflict.timeToConflictSec() <= ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC + 5;
        if (expired || fpMismatch || speedTooLate || cached.option() == null || cached.option().objectId() == null) {
            stateStore.removeCachedAiIntent(conflict.id(), cached);
            return null;
        }

        ManeuverOption opt = cached.option();
        String optObjId = opt.objectId();
        AgentState optState = ForesightGeoMath.findStateById(states, optObjId);
        if (ForesightGeoMath.isMannedObject(optObjId)
                || stateStore.getManeuverOverride(optObjId) != null
                || dispatchedInTick.contains(optObjId)
                || optState == null) {
            return null;
        }

        ManeuverRequest req = new ManeuverRequest(
                optObjId, opt.kind(), opt.delaySec(), opt.altitudeDeltaM(), opt.lateralOffsetM(), opt.targetSpeedMps());
        int fastHorizon = Math.min(300, Math.max(180, conflict.timeToConflictSec() + 120));
        BypassSelection bypass = null;
        Map<String, BypassSelection> precomputed = Map.of();
        if ("lateral".equalsIgnoreCase(opt.kind()) && opt.lateralOffsetM() != null) {
            ForesightAgent co = optState.object();
            List<GeoPoint> wps = optState.remainingWaypoints();
            double fwdM = !wps.isEmpty() ? Math.max(450.0, Math.min(2500.0,
                    ForesightGeoMath.haversineMeters(co.lat(), co.lon(), wps.getFirst().lat(), wps.getFirst().lon()))) : 600.0;
            double offM = Math.abs(opt.lateralOffsetM()) >= 100.0 ? Math.abs(opt.lateralOffsetM()) : 500.0;
            GeoPoint loc = conflict.location() != null
                    ? new GeoPoint(conflict.location().lat(), conflict.location().lon()) : null;
            bypass = bypassPlanner.chooseSafeLateralBypass(
                    optObjId, co.lat(), co.lon(), co.altitudeM(), co.headingDeg(), fwdM, offM,
                    loc, states, wps, true, tickZones, null, null, checker);
            precomputed = Map.of(optObjId, bypass);
        }

        Integer altCpa = "altitude".equalsIgnoreCase(opt.kind()) ? 0 : null;
        AgentState maneuvered = solver.applyInitialManeuver(
                optState, List.of(req), states, fastHorizon, precomputed, altCpa, tickZones, checker);
        boolean cleared;
        if (bypass != null && !bypass.airspaceSafe()) {
            cleared = false;
        } else if (tickBaseline != null) {
            CandidateDeltaResult delta = deltaEvaluator.evaluateCandidateDelta(
                    tickBaseline, tickBaseline.indexOf(optObjId), maneuvered, fastHorizon,
                    tickBaseline.indexOf(primaryId), tickBaseline.indexOf(secondaryId), 150.0, 0.0);
            cleared = delta.clearedGlobal();
        } else {
            cleared = deltaEvaluator.isSingleAgentClearOfConflicts(
                    states, maneuvered, ForesightGeoMath.findStateIndexById(states, optObjId),
                    fastHorizon, 10, tickWinds);
        }

        if (cleared) {
            return new VerifiedCachedSelection(ForesightVmMapper.toVmOption(opt), bypass);
        }
        stateStore.removeCachedAiIntent(conflict.id(), cached);
        return null;
    }
}
