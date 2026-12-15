package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.AStarGridBuilder.SearchWorkspace;
import com.utm.intelligence.foresight.domain.LateralBypassPlanner.AirspacePathSafetyChecker;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator.CostBreakdown;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator.EvaluationInput;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator.WeightProfile;
import com.utm.intelligence.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.CandidateDeltaResult;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ManeuverRequest;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.RejoinTarget;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.VerifiedCandidate;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public final class TacticalDeconflictionSolver {

    private final MultiObjectiveCostEvaluator costEvaluator;
    private final HorizontalCpaEstimator cpaEstimator;
    private final CandidateDeltaEvaluator deltaEvaluator;
    private final LateralBypassPlanner bypassPlanner;

    public TacticalDeconflictionSolver(
            MultiObjectiveCostEvaluator costEvaluator,
            HorizontalCpaEstimator cpaEstimator,
            CandidateDeltaEvaluator deltaEvaluator,
            LateralBypassPlanner bypassPlanner) {
        this.costEvaluator = costEvaluator != null ? costEvaluator : new MultiObjectiveCostEvaluator();
        this.cpaEstimator = cpaEstimator;
        this.deltaEvaluator = deltaEvaluator;
        this.bypassPlanner = bypassPlanner;
    }

    public AgentState applyInitialManeuver(
            AgentState state,
            List<ManeuverRequest> maneuvers,
            List<AgentState> allStates,
            int horizonSec,
            Map<String, BypassSelection> precomputedLateralBypasses,
            Integer precomputedCpaSec,
            List<RestrictedZone> activeZones,
            AirspacePathSafetyChecker safetyChecker) {
        ForesightAgent out = state.object();
        Double targetAlt = state.targetAltitudeM();
        Double returnCruiseAlt = state.returnCruiseAltM();
        Long maneuverStartedAtMs = state.maneuverStartedAtMs();
        int pendingAltDelaySec = state.pendingAltitudeDelaySec();
        Double pendingTargetAlt = state.pendingTargetAltitudeM();
        int remainingSpeedSec = state.remainingSpeedSec();
        int remainingHold = state.remainingHoldSec();
        double resumeHeading = state.resumeHeadingDeg();
        double resumeSpeed = out.speedMps() > 0.5 ? out.speedMps() : state.resumeSpeedMps();
        List<GeoPoint> nextWaypoints = state.remainingWaypoints() != null ? state.remainingWaypoints() : List.of();

        for (ManeuverRequest m : maneuvers) {
            if (!out.id().equals(m.objectId())) {
                continue;
            }
            if ("altitude".equalsIgnoreCase(m.kind()) && m.altitudeDeltaM() != null) {
                double baseAlt = targetAlt != null ? targetAlt : out.altitudeM();
                double shiftedAlt;
                if (out.id().startsWith("flight:")) {
                    double candidateAlt = baseAlt + m.altitudeDeltaM();
                    double rawShiftedAlt = candidateAlt < 35.0
                            ? Math.min(145.0, baseAlt + Math.max(45.0, Math.abs(m.altitudeDeltaM())))
                            : Math.max(35.0, Math.min(145.0, candidateAlt));
                    shiftedAlt = Math.round(rawShiftedAlt);
                    int leadSec = cpaEstimator.computeAltitudeTacticalLeadSec(baseAlt, shiftedAlt);
                    int cpaHorizonSec = Math.min(ForesightConstants.AUTO_MONITOR_HORIZON_SEC, horizonSec);
                    int cpaSec = precomputedCpaSec != null
                            ? precomputedCpaSec
                            : cpaEstimator.estimateHorizontalCpaSec(
                                    HorizontalCpaEstimator.withCleanAltitudeProbe(state, baseAlt),
                                    allStates, baseAlt, null, cpaHorizonSec);
                    if (cpaSec > leadSec && Math.abs(baseAlt - shiftedAlt) > 1.0) {
                        targetAlt = baseAlt;
                        returnCruiseAlt = baseAlt;
                        pendingAltDelaySec = cpaSec - leadSec;
                        pendingTargetAlt = shiftedAlt;
                        maneuverStartedAtMs = null;
                        continue;
                    }
                } else {
                    shiftedAlt = Math.max(30.0, out.altitudeM() + m.altitudeDeltaM());
                }
                double diff = shiftedAlt - out.altitudeM();
                double vertRate = Math.abs(diff) > 1.0
                        ? (diff > 0.0
                                ? ForesightConstants.ALTITUDE_TACTICAL_CLIMB_RATE_MPS
                                : -ForesightConstants.ALTITUDE_TACTICAL_DESCENT_RATE_MPS)
                        : 0.0;
                out = new ForesightAgent(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        Math.abs(diff) <= 1.0 ? shiftedAlt : out.altitudeM(),
                        out.headingDeg(), out.speedMps(), vertRate);
                if (returnCruiseAlt == null && Math.abs(baseAlt - shiftedAlt) > 1.0) {
                    returnCruiseAlt = baseAlt;
                }
                targetAlt = shiftedAlt;
                pendingAltDelaySec = 0;
                pendingTargetAlt = null;
                maneuverStartedAtMs = null;
            } else if ("speed".equalsIgnoreCase(m.kind()) && m.targetSpeedMps() != null) {
                double clampedSpeed = Math.max(4.0, Math.min(22.0, m.targetSpeedMps()));
                double baseSpeed = out.speedMps() > 0.5 ? out.speedMps() : state.resumeSpeedMps();
                resumeSpeed = baseSpeed;
                double bandAlt = targetAlt != null ? targetAlt : out.altitudeM();
                int cpaHorizonSec = Math.min(ForesightConstants.AUTO_MONITOR_HORIZON_SEC, horizonSec);
                int cpaSec = precomputedCpaSec != null
                        ? precomputedCpaSec
                        : cpaEstimator.estimateHorizontalCpaSec(
                                HorizontalCpaEstimator.withCleanAltitudeProbe(state, bandAlt),
                                allStates, bandAlt, null, cpaHorizonSec);
                int requiredHoldSec = cpaSec > 0
                        ? Math.min(540, cpaSec
                                + (int) Math.round(cpaSec * Math.max(0.15, baseSpeed / clampedSpeed - 1.0)) + 40)
                        : 120;
                remainingSpeedSec = (m.delaySec() != null && m.delaySec() > requiredHoldSec)
                        ? m.delaySec()
                        : requiredHoldSec;
                out = new ForesightAgent(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        out.altitudeM(), out.headingDeg(), clampedSpeed, out.verticalSpeedMps());
            } else if ("lateral".equalsIgnoreCase(m.kind()) && m.lateralOffsetM() != null) {
                double offsetMag = Math.abs(m.lateralOffsetM()) >= 100.0 ? Math.abs(m.lateralOffsetM()) : 500.0;
                double forwardM = !nextWaypoints.isEmpty()
                        ? Math.max(450.0, Math.min(2500.0, ForesightGeoMath.haversineMeters(
                                out.lat(), out.lon(), nextWaypoints.getFirst().lat(), nextWaypoints.getFirst().lon())))
                        : 600.0;
                BypassSelection selection = precomputedLateralBypasses != null
                        ? precomputedLateralBypasses.get(out.id())
                        : null;
                if (selection == null) {
                    GeoPoint cpaHint = ForesightGeoMath.findNearestTrafficMidpoint(out, allStates);
                    selection = bypassPlanner.chooseSafeLateralBypass(
                            out.id(), out.lat(), out.lon(), out.altitudeM(), out.headingDeg(),
                            forwardM, offsetMag, cpaHint, allStates, nextWaypoints, true,
                            activeZones, null, null, safetyChecker);
                }
                GeoPoint bypass = selection.waypoint();
                nextWaypoints = RouteWaypointExtractor.insertLateralBypassWaypoints(
                        nextWaypoints, selection.bypassWaypoints(), out.headingDeg(), selection.replaceFirstWaypoint());
                double bypassHeading = ForesightGeoMath.bearingDeg(out.lat(), out.lon(), bypass.lat(), bypass.lon());
                resumeHeading = bypassHeading;
                out = new ForesightAgent(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        out.altitudeM(), bypassHeading,
                        out.speedMps() > 0.5 ? out.speedMps() : resumeSpeed,
                        out.verticalSpeedMps());
            } else if ("hold".equalsIgnoreCase(m.kind()) && m.delaySec() != null && m.delaySec() > 0) {
                remainingHold = Math.max(remainingHold, m.delaySec());
                out = new ForesightAgent(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        out.altitudeM(), out.headingDeg(), 0.0, 0.0);
            }
        }
        return new AgentState(
                out, targetAlt, remainingHold, resumeHeading, resumeSpeed, nextWaypoints,
                state.flightType(), state.batteryPercentage(), returnCruiseAlt, maneuverStartedAtMs,
                pendingAltDelaySec, pendingTargetAlt, remainingSpeedSec,
                state.priority(), state.specialOperation(), state.flightStatus());
    }

    public VerifiedCandidate buildVerifiedHoldCandidate(
            ConflictSummary conflict, BaselineTrajectoryCache baseline, boolean hasLiveStates,
            AgentState targetState, String pairA, String pairB, String targetId,
            double horizThresholdM, double vertThresholdM, WeightProfile profile) {
        int chosenDelaySec = Math.max(60, Math.min(120,
                conflict.timeToConflictSec() > 0 ? conflict.timeToConflictSec() + 30 : 90));
        boolean cleared = false, clearedPrimary = false;
        int secConflicts = 0;
        double minHorizAfterM = 180.0;

        if (hasLiveStates && baseline != null && targetState != null) {
            int[] durations = { 45, 60, 90, 120, 150, 180 };
            int targetIdx = baseline.indexOf(targetId), pairAIdx = baseline.indexOf(pairA), pairBIdx = baseline.indexOf(pairB);
            double bestSep = -1.0;
            int bestDur = 120, bestSecConflicts = Integer.MAX_VALUE;
            boolean bestPrimaryCleared = false;
            for (int dur : durations) {
                ManeuverRequest m = new ManeuverRequest(targetId, "hold", dur, null, null);
                int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + dur + 60));
                AgentState maneuvered = applyInitialManeuver(
                        targetState, List.of(m), baseline.states, simHorizonSec, Map.of(), null, List.of(), null);
                CandidateDeltaResult delta = deltaEvaluator.evaluateCandidateDelta(
                        baseline, targetIdx, maneuvered, simHorizonSec, pairAIdx, pairBIdx, horizThresholdM, 0.0);
                double sepM = delta.minPairHorizSepM();
                if (delta.clearedGlobal()) {
                    chosenDelaySec = dur; minHorizAfterM = sepM;
                    cleared = true; clearedPrimary = true; secConflicts = 0; break;
                }
                if (isBetterFallback(delta.clearedPrimary(), bestPrimaryCleared,
                        delta.secondaryConflictCount(), bestSecConflicts, sepM, bestSep)) {
                    bestSep = sepM; bestDur = dur;
                    bestPrimaryCleared = delta.clearedPrimary(); bestSecConflicts = delta.secondaryConflictCount();
                }
            }
            if (!cleared) {
                chosenDelaySec = bestDur;
                minHorizAfterM = bestSep >= 0.0 ? bestSep : Math.max(0.0, conflict.minSeparationM());
                clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
            }
        }

        double speedMps = resolveSpeedOrDefault(targetState);
        int sepDisplayM = (int) Math.round(Math.max(0.0, minHorizAfterM));
        CostBreakdown cost = costEvaluator.evaluate(new EvaluationInput(
                "hold", !hasLiveStates || clearedPrimary, secConflicts, sepDisplayM, horizThresholdM,
                0.0, vertThresholdM, chosenDelaySec, 0.0, 0.0, speedMps, true), profile);
        ManeuverOption option = ManeuverOptionFormatter.formatHold(
                targetId, chosenDelaySec, sepDisplayM, horizThresholdM, secConflicts, cost);
        return new VerifiedCandidate(option, cleared, sepDisplayM, cost);
    }

    public VerifiedCandidate buildVerifiedAltitudeCandidate(
            ConflictSummary conflict, BaselineTrajectoryCache baseline, Map<String, Integer> precomputedCpaCache,
            boolean hasLiveStates, AgentState primaryState, AgentState secondaryState,
            String pairA, String pairB, String targetId,
            double horizThresholdM, double vertThresholdM, WeightProfile profile) {
        double baseAlt = resolvePlannedCruiseAltitudeM(primaryState, conflict.altitudeM());
        double otherAlt = resolvePlannedCruiseAltitudeM(secondaryState, conflict.altitudeM());
        double downTarget = Math.max(35.0, Math.round(baseAlt - 50.0));
        double upTarget = Math.min(145.0, Math.round(baseAlt + 50.0));
        boolean preferClimb = baseAlt < 80.0;
        if (preferClimb && Math.abs(upTarget - otherAlt) < Math.abs(downTarget - otherAlt) && downTarget <= baseAlt - 35.0) {
            preferClimb = false;
        } else if (!preferClimb && Math.abs(downTarget - otherAlt) < Math.abs(upTarget - otherAlt) && upTarget >= baseAlt + 35.0) {
            preferClimb = true;
        }
        if (profile == WeightProfile.LOW_BATTERY && Math.abs(downTarget - baseAlt) >= 35.0
                && Math.abs(downTarget - otherAlt) >= 35.0) {
            preferClimb = false;
        }

        double[] candidateTargets = preferClimb ? new double[] { upTarget, downTarget } : new double[] { downTarget, upTarget };
        double chosenTarget = candidateTargets[0], minHorizAfterM = conflict.minSeparationM();
        double effectiveVertSepM = Math.abs(chosenTarget - otherAlt);
        boolean cleared = false, clearedPrimary = false;
        int secConflicts = 0;

        if (hasLiveStates && baseline != null && primaryState != null) {
            int targetIdx = baseline.indexOf(targetId), pairAIdx = baseline.indexOf(pairA), pairBIdx = baseline.indexOf(pairB);
            int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + 180));
            double probeAlt = primaryState.targetAltitudeM() != null
                    ? primaryState.targetAltitudeM() : primaryState.object().altitudeM();
            Integer precomputedCpa = resolveCachedBaselineCpaSec(
                    baseline, precomputedCpaCache, primaryState, targetIdx, probeAlt, simHorizonSec);
            double bestVertSep = -1.0, bestTarget = candidateTargets[0], bestHoriz = conflict.minSeparationM();
            boolean bestPrimaryCleared = false;
            int bestSecConflicts = Integer.MAX_VALUE;
            for (double targetCand : candidateTargets) {
                double delta = targetCand - baseAlt;
                if (Math.abs(delta) < 35.0) continue;
                ManeuverRequest m = new ManeuverRequest(targetId, "altitude", null, delta, null);
                AgentState maneuvered = applyInitialManeuver(
                        primaryState, List.of(m), baseline.states, simHorizonSec, Map.of(), precomputedCpa, List.of(), null);
                CandidateDeltaResult deltaRes = deltaEvaluator.evaluateCandidateDelta(
                        baseline, targetIdx, maneuvered, simHorizonSec, pairAIdx, pairBIdx, horizThresholdM, Math.abs(delta));
                double vertSep = deltaRes.minVertSepDuringHorizProximity(), horizSep = deltaRes.minPairHorizSepM();
                if (deltaRes.clearedGlobal()) {
                    chosenTarget = targetCand; minHorizAfterM = horizSep; effectiveVertSepM = vertSep;
                    cleared = true; clearedPrimary = true; secConflicts = 0; break;
                }
                if (isBetterFallback(deltaRes.clearedPrimary(), bestPrimaryCleared,
                        deltaRes.secondaryConflictCount(), bestSecConflicts, vertSep, bestVertSep)) {
                    bestVertSep = vertSep; bestTarget = targetCand; bestHoriz = horizSep;
                    bestPrimaryCleared = deltaRes.clearedPrimary(); bestSecConflicts = deltaRes.secondaryConflictCount();
                }
            }
            if (!cleared && bestVertSep >= 0.0) {
                chosenTarget = bestTarget; minHorizAfterM = bestHoriz; effectiveVertSepM = bestVertSep;
                clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
            }
        }

        int targetAltM = (int) Math.round(chosenTarget);
        double altDelta = targetAltM - baseAlt;
        if (Math.abs(altDelta) < 35.0) {
            altDelta = targetAltM >= baseAlt ? 50.0 : -50.0;
            targetAltM = (int) Math.round(Math.max(35.0, Math.min(145.0, baseAlt + altDelta)));
        }
        int absDeltaM = (int) Math.round(Math.abs(altDelta));
        int transitionSec = Math.max(6, (int) Math.round(absDeltaM / 4.5));
        CostBreakdown cost = costEvaluator.evaluate(new EvaluationInput(
                "altitude", !hasLiveStates || clearedPrimary, secConflicts, minHorizAfterM, horizThresholdM,
                Math.max(absDeltaM, effectiveVertSepM), vertThresholdM, 0, altDelta, 0.0,
                resolveSpeedOrDefault(primaryState), true), profile);
        ManeuverOption option = ManeuverOptionFormatter.formatAltitude(
                targetId, targetAltM, altDelta, absDeltaM, transitionSec, vertThresholdM, secConflicts, cost);
        return new VerifiedCandidate(option, cleared, Math.max(absDeltaM, minHorizAfterM), cost);
    }

    public VerifiedCandidate buildVerifiedLateralCandidate(
            ConflictSummary conflict, List<AgentState> liveStates, BaselineTrajectoryCache baseline,
            boolean hasLiveStates, AgentState targetState, String pairA, String pairB, String targetId,
            double horizThresholdM, double vertThresholdM, WeightProfile profile,
            List<RestrictedZone> activeZones, AirspacePathSafetyChecker safetyChecker,
            AtomicReference<BypassSelection> chosenBypassOut) {
        double chosenOffsetM = 400.0, minHorizAfterM = 200.0, addedKm = 0.4;
        boolean cleared = false, clearedPrimary = false, airspaceSafe = true, usedAStar = false;
        int secConflicts = 0;
        BypassSelection chosenSelection = null;

        if (hasLiveStates && baseline != null && targetState != null) {
            ForesightAgent curObj = targetState.object();
            List<GeoPoint> wps = targetState.remainingWaypoints();
            double forwardM = !wps.isEmpty()
                    ? Math.max(450.0, Math.min(2500.0, ForesightGeoMath.haversineMeters(
                            curObj.lat(), curObj.lon(), wps.getFirst().lat(), wps.getFirst().lon())))
                    : 600.0;
            RejoinTarget rejoinTarget = RouteWaypointExtractor.resolveLateralRejoinTarget(
                    curObj.lat(), curObj.lon(), curObj.headingDeg(), forwardM, wps);
            SearchWorkspace sharedWs = (bypassPlanner.getPathfinder().isEnabled()
                    && activeZones != null && !activeZones.isEmpty())
                            ? bypassPlanner.getPathfinder().prepareWorkspace(
                                    curObj.lat(), curObj.lon(), rejoinTarget.point().lat(), rejoinTarget.point().lon(),
                                    curObj.altitudeM(), conflict.location(), activeZones)
                            : null;

            int targetIdx = baseline.indexOf(targetId), pairAIdx = baseline.indexOf(pairA), pairBIdx = baseline.indexOf(pairB);
            double[] offsets = { 300.0, 400.0, 500.0, 650.0 };
            double bestSep = -1.0, bestOffset = 400.0, bestAddedKm = 0.4;
            boolean bestSafe = true, bestUsedAStar = false, bestPrimaryCleared = false;
            int bestSecConflicts = Integer.MAX_VALUE;
            BypassSelection bestSelection = null;

            for (double offset : offsets) {
                ManeuverRequest m = new ManeuverRequest(targetId, "lateral", null, null, offset);
                int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + 180));
                BypassSelection selection = bypassPlanner.chooseSafeLateralBypass(
                        targetId, curObj.lat(), curObj.lon(), curObj.altitudeM(), curObj.headingDeg(),
                        forwardM, offset, conflict.location(), liveStates, wps, true,
                        activeZones, rejoinTarget, sharedWs, safetyChecker);
                Map<String, BypassSelection> precomputed = selection != null ? Map.of(targetId, selection) : Map.of();
                AgentState maneuvered = applyInitialManeuver(
                        targetState, List.of(m), liveStates, simHorizonSec, precomputed, null, activeZones, safetyChecker);
                CandidateDeltaResult delta = deltaEvaluator.evaluateCandidateDelta(
                        baseline, targetIdx, maneuvered, simHorizonSec, pairAIdx, pairBIdx, horizThresholdM, 0.0);
                double sepM = delta.minPairHorizSepM();
                double deltaKm = selection.usedAStar() && selection.addedKm() > 0.0
                        ? selection.addedKm()
                        : ForesightGeoMath.computeAddedBypassKm(curObj, selection.bypassWaypoints(), wps);

                if (delta.clearedGlobal() && selection.airspaceSafe()) {
                    chosenOffsetM = offset; minHorizAfterM = sepM; addedKm = deltaKm;
                    airspaceSafe = true; usedAStar = selection.usedAStar();
                    cleared = true; clearedPrimary = true; secConflicts = 0; chosenSelection = selection; break;
                }
                if (isBetterFallback(delta.clearedPrimary() && selection.airspaceSafe(),
                        bestPrimaryCleared && bestSafe, delta.secondaryConflictCount(), bestSecConflicts, sepM, bestSep)) {
                    bestSep = sepM; bestOffset = offset; bestAddedKm = deltaKm;
                    bestSafe = selection.airspaceSafe(); bestUsedAStar = selection.usedAStar();
                    bestPrimaryCleared = delta.clearedPrimary(); bestSecConflicts = delta.secondaryConflictCount();
                    bestSelection = selection;
                }
            }
            if (!cleared && bestSep >= 0.0) {
                chosenOffsetM = bestOffset; minHorizAfterM = bestSep; addedKm = bestAddedKm;
                airspaceSafe = bestSafe; usedAStar = bestUsedAStar; clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
                chosenSelection = bestSelection;
            }
        }
        if (chosenBypassOut != null && chosenSelection != null) {
            chosenBypassOut.set(chosenSelection);
        }

        int sepDisplayM = (int) Math.round(Math.max(0.0, minHorizAfterM));
        double formattedKm = Math.max(0.1, Math.round(addedKm * 10.0) / 10.0);
        CostBreakdown cost = costEvaluator.evaluate(new EvaluationInput(
                "lateral", !hasLiveStates || clearedPrimary, secConflicts, sepDisplayM, horizThresholdM,
                0.0, vertThresholdM, 0, 0.0, formattedKm, resolveSpeedOrDefault(targetState), airspaceSafe), profile);
        ManeuverOption option = ManeuverOptionFormatter.formatLateral(
                targetId, chosenOffsetM, sepDisplayM, horizThresholdM, formattedKm, airspaceSafe, usedAStar, secConflicts, cost);
        return new VerifiedCandidate(option, cleared, sepDisplayM, cost);
    }

    public VerifiedCandidate buildVerifiedSpeedCandidate(
            ConflictSummary conflict, List<AgentState> liveStates, BaselineTrajectoryCache baseline,
            Map<String, Integer> precomputedCpaCache, boolean hasLiveStates, AgentState targetState,
            String pairA, String pairB, String targetId, String altPartnerTargetId,
            double horizThresholdM, double vertThresholdM, WeightProfile profile) {
        String chosenTargetId = targetId;
        AgentState chosenTargetState = targetState;
        double baseSpeed = resolveSpeedOrDefault(chosenTargetState);
        double chosenSpeed = Math.max(6.0, Math.round(baseSpeed * 0.75));
        boolean earlyEnoughForSpeed = conflict.timeToConflictSec() > ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC + 5;
        boolean cleared = false, clearedPrimary = false;
        int secConflicts = 0;
        double minHorizAfterM = hasLiveStates && !earlyEnoughForSpeed ? Math.max(0.0, conflict.minSeparationM()) : 180.0;

        if (hasLiveStates && baseline != null && earlyEnoughForSpeed) {
            List<String> candidateTargetIds = new ArrayList<>();
            if (targetId != null) candidateTargetIds.add(targetId);
            if (altPartnerTargetId != null && !altPartnerTargetId.equals(targetId)) candidateTargetIds.add(altPartnerTargetId);

            int pairAIdx = baseline.indexOf(pairA), pairBIdx = baseline.indexOf(pairB);
            int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + 180));
            double[] ratios = { 0.80, 0.70, 0.60, 0.50 };
            double bestSep = -1.0, bestSpeed = chosenSpeed, bestBaseSpeed = baseSpeed;
            String bestTargetId = targetId;
            AgentState bestTargetState = targetState;
            boolean bestPrimaryCleared = false;
            int bestSecConflicts = Integer.MAX_VALUE;

            outerLoop: for (double ratio : ratios) {
                for (String candId : candidateTargetIds) {
                    int candIdx = baseline.indexOf(candId);
                    AgentState candState = candIdx >= 0
                            ? liveStates.get(candIdx) : ForesightGeoMath.findStateById(liveStates, candId);
                    if (candState == null || candState.object() == null) continue;
                    double candBaseSpeed = resolveSpeedOrDefault(candState);
                    double candSpeed = Math.max(6.0, Math.min(candBaseSpeed - 2.0, Math.round(candBaseSpeed * ratio)));
                    if (candSpeed >= candBaseSpeed - 1.5) continue;
                    int holdDurSec = Math.min(540, conflict.timeToConflictSec()
                            + (int) Math.round(conflict.timeToConflictSec() * Math.max(0.15, candBaseSpeed / candSpeed - 1.0))
                            + 40);
                    ManeuverRequest m = new ManeuverRequest(candId, "speed", holdDurSec, null, null, candSpeed);
                    double bandAlt = candState.targetAltitudeM() != null
                            ? candState.targetAltitudeM() : candState.object().altitudeM();
                    Integer precomputedCpa = resolveCachedBaselineCpaSec(
                            baseline, precomputedCpaCache, candState, candIdx, bandAlt, simHorizonSec);
                    AgentState maneuvered = applyInitialManeuver(
                            candState, List.of(m), liveStates, simHorizonSec, Map.of(), precomputedCpa, List.of(), null);
                    CandidateDeltaResult delta = deltaEvaluator.evaluateCandidateDelta(
                            baseline, candIdx, maneuvered, simHorizonSec, pairAIdx, pairBIdx, horizThresholdM, 0.0);
                    double sepM = delta.minPairHorizSepM();
                    if (delta.clearedGlobal()) {
                        chosenTargetId = candId; chosenTargetState = candState; baseSpeed = candBaseSpeed;
                        chosenSpeed = candSpeed; minHorizAfterM = sepM;
                        cleared = true; clearedPrimary = true; secConflicts = 0; break outerLoop;
                    }
                    if (isBetterFallback(delta.clearedPrimary(), bestPrimaryCleared,
                            delta.secondaryConflictCount(), bestSecConflicts, sepM, bestSep)) {
                        bestSep = sepM; bestSpeed = candSpeed; bestTargetId = candId;
                        bestTargetState = candState; bestBaseSpeed = candBaseSpeed;
                        bestPrimaryCleared = delta.clearedPrimary(); bestSecConflicts = delta.secondaryConflictCount();
                    }
                }
            }
            if (!cleared && bestSep >= 0.0) {
                chosenTargetId = bestTargetId; chosenTargetState = bestTargetState;
                baseSpeed = bestBaseSpeed; chosenSpeed = bestSpeed; minHorizAfterM = bestSep;
                clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
            }
        }

        WeightProfile effectiveProfile = chosenTargetState != null
                ? costEvaluator.resolveProfile(chosenTargetState.flightType(), chosenTargetState.batteryPercentage())
                : profile;
        int estDelaySec = Math.max(5, (int) Math.round(
                Math.max(15.0, conflict.timeToConflictSec()) * Math.max(0.05, baseSpeed / chosenSpeed - 1.0)));
        int speedDeltaAbs = Math.max(1, (int) Math.round(Math.abs(baseSpeed - chosenSpeed)));
        int sepDisplayM = (int) Math.round(Math.max(0.0, minHorizAfterM));
        CostBreakdown cost = costEvaluator.evaluate(new EvaluationInput(
                "speed", earlyEnoughForSpeed && (!hasLiveStates || clearedPrimary), secConflicts, sepDisplayM,
                horizThresholdM, 0.0, vertThresholdM, estDelaySec, 0.0, 0.0, baseSpeed, true, chosenSpeed),
                effectiveProfile);
        ManeuverOption option = ManeuverOptionFormatter.formatSpeed(
                chosenTargetId, chosenSpeed, speedDeltaAbs, estDelaySec, sepDisplayM,
                conflict.timeToConflictSec(), horizThresholdM, earlyEnoughForSpeed, secConflicts, cost);
        return new VerifiedCandidate(option, earlyEnoughForSpeed && cleared, sepDisplayM, cost);
    }

    private Integer resolveCachedBaselineCpaSec(
            BaselineTrajectoryCache baseline, Map<String, Integer> cache,
            AgentState state, int targetIdx, double cruiseAltBandM, int horizonSec) {
        if (baseline == null || state == null || targetIdx < 0) return null;
        int cpaHorizonSec = Math.min(ForesightConstants.AUTO_MONITOR_HORIZON_SEC, horizonSec);
        String key = targetIdx + ":" + Math.round(cruiseAltBandM) + ":" + cpaHorizonSec;
        Integer cached = cache.get(key);
        if (cached != null) return cached;
        int computed = state.remainingSpeedSec() == 0
                ? cpaEstimator.estimateHorizontalCpaSecFromBaseline(baseline, targetIdx, cruiseAltBandM, null, cpaHorizonSec)
                : cpaEstimator.estimateHorizontalCpaSec(
                        HorizontalCpaEstimator.withCleanAltitudeProbe(state, cruiseAltBandM),
                        baseline.states, cruiseAltBandM, null, cpaHorizonSec);
        cache.put(key, computed);
        return computed;
    }

    private static double resolvePlannedCruiseAltitudeM(AgentState state, double fallbackAltM) {
        if (state == null) return fallbackAltM;
        if (state.targetAltitudeM() != null && state.targetAltitudeM() > 20.0) return state.targetAltitudeM();
        return state.object() != null ? state.object().altitudeM() : fallbackAltM;
    }

    private static double resolveSpeedOrDefault(AgentState state) {
        return state != null && state.object() != null && state.object().speedMps() > 1.0
                ? state.object().speedMps()
                : ForesightConstants.DEMO_CRUISE_SPEED_MPS;
    }

    private static boolean isBetterFallback(
            boolean candValid, boolean bestValid, int candSec, int bestSec, double candMetric, double bestMetric) {
        return (candValid && !bestValid)
                || (candValid == bestValid && candSec < bestSec)
                || (candValid == bestValid && candSec == bestSec && candMetric > bestMetric);
    }
}
