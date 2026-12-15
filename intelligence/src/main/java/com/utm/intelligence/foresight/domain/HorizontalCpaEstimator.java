package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.intelligence.foresight.domain.model.EnuFrame;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.MutableAgentCursor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class HorizontalCpaEstimator {

    private final DynamicUncertaintyModel uncertaintyModel;

    public HorizontalCpaEstimator(DynamicUncertaintyModel uncertaintyModel) {
        this.uncertaintyModel = uncertaintyModel != null ? uncertaintyModel : DynamicUncertaintyModel.defaultModel();
    }

    public int computeAltitudeTacticalLeadSec(double baseCruiseAltM, double targetAltM) {
        double rate = targetAltM < baseCruiseAltM
                ? ForesightConstants.ALTITUDE_TACTICAL_DESCENT_RATE_MPS
                : ForesightConstants.ALTITUDE_TACTICAL_CLIMB_RATE_MPS;
        int transitionSec = (int) Math.ceil(Math.abs(targetAltM - baseCruiseAltM) / rate);
        return Math.max(
                ForesightConstants.ALTITUDE_TACTICAL_MIN_LEAD_SEC,
                Math.min(
                        ForesightConstants.ALTITUDE_TACTICAL_MAX_LEAD_SEC,
                        transitionSec + ForesightConstants.ALTITUDE_TACTICAL_WELL_CLEAR_ENTRY_SEC
                                + ForesightConstants.ALTITUDE_TACTICAL_STABILIZE_MARGIN_SEC));
    }

    public static AgentState withCleanAltitudeProbe(AgentState s, double cruiseAltBandM) {
        return new AgentState(
                s.object(), cruiseAltBandM, s.remainingHoldSec(), s.resumeHeadingDeg(),
                s.resumeSpeedMps(), s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                null, null, 0, null, 0,
                s.priority(), s.specialOperation(), s.flightStatus());
    }

    public static AgentState withNominalSpeedProbe(AgentState s, double cruiseAltBandM, double nominalSpeedMps) {
        ForesightAgent o = s.object();
        ForesightAgent probeObj = Math.abs(o.speedMps() - nominalSpeedMps) <= 1e-4
                ? o
                : new ForesightAgent(
                        o.id(), o.kind(), o.label(), o.lat(), o.lon(), o.altitudeM(),
                        o.headingDeg(), nominalSpeedMps, o.verticalSpeedMps());
        return new AgentState(
                probeObj, cruiseAltBandM, s.remainingHoldSec(), s.resumeHeadingDeg(),
                nominalSpeedMps, s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                null, null, 0, null, 0,
                s.priority(), s.specialOperation(), s.flightStatus());
    }

    public int estimateHorizontalCpaSec(
            AgentState selfState,
            List<AgentState> allStates,
            double cruiseAltBandM,
            String preferredPartnerObjectId,
            int maxHorizonSec) {
        if (selfState == null || selfState.object() == null || allStates == null || allStates.isEmpty()) {
            return -1;
        }
        String selfId = selfState.object().id();
        boolean selfManned = "manned".equals(selfState.object().kind());
        List<AgentState> others = new ArrayList<>();
        for (AgentState other : allStates) {
            if (other == null || other.object() == null || selfId.equals(other.object().id())) {
                continue;
            }
            if (selfManned && "manned".equals(other.object().kind())) {
                continue;
            }
            if (isPartnerOrNearCruiseBand(other, cruiseAltBandM, preferredPartnerObjectId)) {
                others.add(withCleanAltitudeProbe(
                        other, other.targetAltitudeM() != null ? other.targetAltitudeM() : other.object().altitudeM()));
            }
        }
        if (others.isEmpty()) {
            return -1;
        }

        int step = maxHorizonSec > 240 ? 10 : 5;
        int steps = Math.max(1, maxHorizonSec / step);
        int otherCount = others.size();
        EnuFrame frame = EnuFrame.fromStates(allStates);
        MutableAgentCursor selfCursor = MutableAgentCursor.fromState(
                withCleanAltitudeProbe(selfState, cruiseAltBandM), frame);
        MutableAgentCursor[] otherCursors = new MutableAgentCursor[otherCount];
        for (int j = 0; j < otherCount; j++) {
            otherCursors[j] = MutableAgentCursor.fromState(others.get(j), frame);
        }

        double[] initialSep = new double[otherCount], step1Sep = new double[otherCount], minSep = new double[otherCount];
        int[] minSepTSec = new int[otherCount];
        boolean[] threatened = new boolean[otherCount];
        double[] prevOx = new double[otherCount], prevOy = new double[otherCount];
        double prevSx = selfCursor.x, prevSy = selfCursor.y;
        double thresh0 = Math.max(
                uncertaintyModel.horizontalThresholdM(0, 0.0), ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M);
        for (int j = 0; j < otherCount; j++) {
            prevOx[j] = otherCursors[j].x;
            prevOy[j] = otherCursors[j].y;
            double d0 = Math.hypot(prevOx[j] - prevSx, prevOy[j] - prevSy);
            initialSep[j] = d0;
            minSep[j] = d0;
            if (d0 < thresh0) threatened[j] = true;
        }

        for (int i = 0; i < steps; i++) {
            int t0 = i * step;
            selfCursor.step(step);
            double curSx = selfCursor.x, curSy = selfCursor.y;
            double dSx = curSx - prevSx, dSy = curSy - prevSy;
            for (int j = 0; j < otherCount; j++) {
                otherCursors[j].step(step);
                double curOx = otherCursors[j].x, curOy = otherCursors[j].y;
                if (i == 0) step1Sep[j] = Math.hypot(curOx - curSx, curOy - curSy);
                double rx = prevOx[j] - prevSx, ry = prevOy[j] - prevSy;
                double drx = (curOx - prevOx[j]) - dSx, dry = (curOy - prevOy[j]) - dSy;
                double vSq = drx * drx + dry * dry;
                double sStar = vSq > 1e-9 ? Math.max(0.0, Math.min(1.0, -(rx * drx + ry * dry) / vSq)) : 0.0;
                double d = Math.hypot(rx + sStar * drx, ry + sStar * dry);
                int tRounded = (int) Math.round(t0 + sStar * step);
                double horizThresh = Math.max(
                        uncertaintyModel.horizontalThresholdM(tRounded, 0.0),
                        ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M);
                if (d < horizThresh) threatened[j] = true;
                if (d < minSep[j]) {
                    minSep[j] = d;
                    minSepTSec[j] = tRounded;
                }
                prevOx[j] = curOx;
                prevOy[j] = curOy;
            }
            prevSx = curSx;
            prevSy = curSy;
        }

        int earliestCpa = Integer.MAX_VALUE;
        for (int j = 0; j < otherCount; j++) {
            if (!threatened[j]) continue;
            boolean pastAndDiverging = minSepTSec[j] == 0 && step1Sep[j] > initialSep[j] + 10.0 && minSep[j] > 50.0;
            if (!pastAndDiverging && minSepTSec[j] < earliestCpa) earliestCpa = minSepTSec[j];
        }
        return earliestCpa == Integer.MAX_VALUE ? -1 : earliestCpa;
    }

    public int estimateHorizontalCpaSecFromBaseline(
            BaselineTrajectoryCache baseline,
            int selfIdx,
            double cruiseAltBandM,
            String preferredPartnerObjectId,
            int maxHorizonSec) {
        if (baseline == null || selfIdx < 0 || selfIdx >= baseline.n) {
            return -1;
        }
        int evalSteps = Math.min(baseline.steps, Math.max(1, maxHorizonSec / baseline.stepSec));
        return scanSharedArraysForCpa(
                baseline.states, selfIdx, null, baseline.frame, cruiseAltBandM, preferredPartnerObjectId,
                baseline.xs, baseline.ys, evalSteps, baseline.stepSec);
    }

    public void refineLiveOverrides(
            List<AgentState> states,
            Map<String, ActiveManeuverOverride> overridesByObjectId,
            Map<String, Integer> refinedTcpaOut) {
        if (states.size() < 2 || overridesByObjectId == null || overridesByObjectId.isEmpty()) {
            return;
        }
        int[] refineIndices = collectRefinableIndices(states, overridesByObjectId);
        if (refineIndices.length == 0) {
            return;
        }

        int sharedStep = 10;
        int sharedSteps = Math.max(1, ForesightConstants.AUTO_MONITOR_HORIZON_SEC / sharedStep);
        SharedSweep shared = refineIndices.length >= 2 ? buildSharedSweep(states, sharedStep, sharedSteps) : null;

        for (int i : refineIndices) {
            AgentState s = states.get(i);
            String objId = s.object().id();
            ActiveManeuverOverride ov = overridesByObjectId.get(objId);
            if (ov == null) continue;
            String partnerObjId = ov.partnerFlightId() != null && !ov.partnerFlightId().isBlank()
                    ? "flight:" + ov.partnerFlightId()
                    : null;

            if ("altitude".equals(ov.kind()) && ov.armed() && s.pendingTargetAltitudeM() != null) {
                double cruiseBand = ov.returnCruiseAltM() != null ? ov.returnCruiseAltM()
                        : (s.targetAltitudeM() != null ? s.targetAltitudeM() : ForesightConstants.DEMO_CRUISE_ALT_M);
                int leadSec = ov.triggerLeadSec() != null
                        ? ov.triggerLeadSec()
                        : computeAltitudeTacticalLeadSec(cruiseBand, ov.targetAltitudeM());
                int liveTcpa = shared != null
                        ? scanSharedArraysForCpa(states, i, null, shared.frame, cruiseBand, partnerObjId,
                                shared.xs, shared.ys, sharedSteps, sharedStep)
                        : estimateHorizontalCpaSec(withCleanAltitudeProbe(s, cruiseBand), states, cruiseBand,
                                partnerObjId, ForesightConstants.AUTO_MONITOR_HORIZON_SEC);
                if (refinedTcpaOut != null) refinedTcpaOut.put(objId, liveTcpa);
                if (liveTcpa >= 0) {
                    states.set(i, new AgentState(
                            s.object(), s.targetAltitudeM(), s.remainingHoldSec(), s.resumeHeadingDeg(),
                            s.resumeSpeedMps(), s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                            s.returnCruiseAltM(), s.maneuverStartedAtMs(),
                            Math.max(1, liveTcpa - leadSec), s.pendingTargetAltitudeM(), s.remainingSpeedSec(),
                            s.priority(), s.specialOperation(), s.flightStatus()));
                }
            } else if ("speed".equals(ov.kind()) && ov.overrideSpeedMps() != null) {
                double bandAlt = s.targetAltitudeM() != null ? s.targetAltitudeM() : s.object().altitudeM();
                double curSpd = Math.max(4.0, s.object().speedMps());
                double nomSpd = Math.max(curSpd, s.resumeSpeedMps());
                AgentState nomProbe = withNominalSpeedProbe(s, bandAlt, nomSpd);
                int liveTcpa = shared != null
                        ? scanSharedArraysForCpa(states, i, nomProbe, shared.frame, bandAlt, partnerObjId,
                                shared.xs, shared.ys, sharedSteps, sharedStep)
                        : estimateHorizontalCpaSec(nomProbe, states, bandAlt, partnerObjId,
                                ForesightConstants.AUTO_MONITOR_HORIZON_SEC);
                if (refinedTcpaOut != null) refinedTcpaOut.put(objId, liveTcpa);
                int dynHold = liveTcpa >= 0
                        ? Math.min(360, liveTcpa
                                + (int) Math.round(liveTcpa * Math.max(0.15, nomSpd / curSpd - 1.0)) + 30)
                        : 25;
                states.set(i, new AgentState(
                        s.object(), s.targetAltitudeM(), s.remainingHoldSec(), s.resumeHeadingDeg(),
                        s.resumeSpeedMps(), s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                        s.returnCruiseAltM(), s.maneuverStartedAtMs(),
                        s.pendingAltitudeDelaySec(), s.pendingTargetAltitudeM(), dynHold,
                        s.priority(), s.specialOperation(), s.flightStatus()));
            }
        }
    }

    private int[] collectRefinableIndices(
            List<AgentState> states, Map<String, ActiveManeuverOverride> overridesByObjectId) {
        int[] buf = new int[Math.min(states.size(), Math.max(4, overridesByObjectId.size()))];
        int count = 0;
        for (int i = 0; i < states.size(); i++) {
            AgentState s = states.get(i);
            ActiveManeuverOverride ov = overridesByObjectId.get(s.object().id());
            if (ov == null) continue;
            boolean needsArmed = "altitude".equals(ov.kind()) && ov.armed() && s.pendingTargetAltitudeM() != null;
            boolean needsSpeed = "speed".equals(ov.kind()) && ov.overrideSpeedMps() != null;
            if (needsArmed || needsSpeed) {
                if (count == buf.length) buf = Arrays.copyOf(buf, buf.length * 2);
                buf[count++] = i;
            }
        }
        return Arrays.copyOf(buf, count);
    }

    private SharedSweep buildSharedSweep(List<AgentState> states, int step, int steps) {
        int n = states.size();
        EnuFrame frame = EnuFrame.fromStates(states);
        double[] xs = new double[(steps + 1) * n];
        double[] ys = new double[(steps + 1) * n];
        MutableAgentCursor[] cursors = new MutableAgentCursor[n];
        for (int k = 0; k < n; k++) {
            AgentState st = states.get(k);
            double probeAlt = st.targetAltitudeM() != null ? st.targetAltitudeM() : st.object().altitudeM();
            cursors[k] = MutableAgentCursor.fromState(withCleanAltitudeProbe(st, probeAlt), frame);
        }
        for (int sIdx = 0; sIdx <= steps; sIdx++) {
            int base = sIdx * n;
            for (int k = 0; k < n; k++) {
                xs[base + k] = cursors[k].x;
                ys[base + k] = cursors[k].y;
            }
            if (sIdx < steps) {
                for (int k = 0; k < n; k++) cursors[k].step(step);
            }
        }
        return new SharedSweep(frame, xs, ys);
    }

    private int scanSharedArraysForCpa(
            List<AgentState> states, int selfIdx, AgentState selfProbeOverride, EnuFrame sharedFrame,
            double cruiseAltBandM, String preferredPartnerObjectId,
            double[] xs, double[] ys, int evalSteps, int step) {
        int n = states.size();
        boolean selfManned = "manned".equals(states.get(selfIdx).object().kind());
        double[] selfXs = null, selfYs = null;
        if (selfProbeOverride != null && sharedFrame != null) {
            selfXs = new double[evalSteps + 1];
            selfYs = new double[evalSteps + 1];
            MutableAgentCursor selfCursor = MutableAgentCursor.fromState(selfProbeOverride, sharedFrame);
            for (int stepIdx = 0; stepIdx <= evalSteps; stepIdx++) {
                selfXs[stepIdx] = selfCursor.x;
                selfYs[stepIdx] = selfCursor.y;
                if (stepIdx < evalSteps) selfCursor.step(step);
            }
        }
        double thresh0 = Math.max(
                uncertaintyModel.horizontalThresholdM(0, 0.0), ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M);
        int earliestCpa = Integer.MAX_VALUE;
        double sxInit = selfXs != null ? selfXs[0] : xs[selfIdx];
        double syInit = selfYs != null ? selfYs[0] : ys[selfIdx];
        for (int j = 0; j < n; j++) {
            if (j == selfIdx) continue;
            AgentState other = states.get(j);
            if (other == null || other.object() == null || (selfManned && "manned".equals(other.object().kind()))) continue;
            if (!isPartnerOrNearCruiseBand(other, cruiseAltBandM, preferredPartnerObjectId)) continue;
            double initialSep = Math.hypot(xs[j] - sxInit, ys[j] - syInit);
            double step1Sep = initialSep, minSep = initialSep;
            int minSepTSec = 0;
            boolean threatened = initialSep < thresh0;
            for (int i = 0; i < evalSteps; i++) {
                int b0 = i * n, b1 = (i + 1) * n;
                double xa0 = selfXs != null ? selfXs[i] : xs[b0 + selfIdx];
                double ya0 = selfYs != null ? selfYs[i] : ys[b0 + selfIdx];
                double xa1 = selfXs != null ? selfXs[i + 1] : xs[b1 + selfIdx];
                double ya1 = selfYs != null ? selfYs[i + 1] : ys[b1 + selfIdx];
                double xb0 = xs[b0 + j], yb0 = ys[b0 + j], xb1 = xs[b1 + j], yb1 = ys[b1 + j];
                if (i == 0) step1Sep = Math.hypot(xb1 - xa1, yb1 - ya1);
                double rx = xb0 - xa0, ry = yb0 - ya0;
                double drx = (xb1 - xb0) - (xa1 - xa0), dry = (yb1 - yb0) - (ya1 - ya0);
                double vSq = drx * drx + dry * dry;
                double sStar = vSq > 1e-9 ? Math.max(0.0, Math.min(1.0, -(rx * drx + ry * dry) / vSq)) : 0.0;
                double d = Math.hypot(rx + sStar * drx, ry + sStar * dry);
                int tRounded = (int) Math.round(i * step + sStar * step);
                double horizThresh = Math.max(
                        uncertaintyModel.horizontalThresholdM(tRounded, 0.0),
                        ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M);
                if (d < horizThresh) threatened = true;
                if (d < minSep) {
                    minSep = d;
                    minSepTSec = tRounded;
                }
            }
            if (!threatened) continue;
            boolean pastAndDiverging = minSepTSec == 0 && step1Sep > initialSep + 10.0 && minSep > 50.0;
            if (!pastAndDiverging && minSepTSec < earliestCpa) earliestCpa = minSepTSec;
        }
        return earliestCpa == Integer.MAX_VALUE ? -1 : earliestCpa;
    }

    private static boolean isPartnerOrNearCruiseBand(
            AgentState other, double cruiseAltBandM, String preferredPartnerObjectId) {
        if (preferredPartnerObjectId != null && preferredPartnerObjectId.equals(other.object().id())) {
            return true;
        }
        return Math.abs(other.object().altitudeM() - cruiseAltBandM) <= 45.0
                || (other.targetAltitudeM() != null && Math.abs(other.targetAltitudeM() - cruiseAltBandM) <= 45.0)
                || (other.returnCruiseAltM() != null && Math.abs(other.returnCruiseAltM() - cruiseAltBandM) <= 45.0);
    }

    private record SharedSweep(EnuFrame frame, double[] xs, double[] ys) {
    }
}
