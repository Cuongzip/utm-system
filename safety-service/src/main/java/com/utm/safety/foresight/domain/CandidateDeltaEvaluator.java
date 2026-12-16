package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.Trajectory4DProjector.ProjectedKinematics;
import com.utm.safety.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.safety.foresight.domain.model.EnuFrame;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CandidateDeltaResult;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.safety.foresight.domain.model.MutableAgentCursor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CandidateDeltaEvaluator {

    private final DynamicUncertaintyModel uncertaintyModel;
    private final Trajectory4DProjector projector;

    public CandidateDeltaEvaluator(
            DynamicUncertaintyModel uncertaintyModel,
            Trajectory4DProjector projector) {
        this.uncertaintyModel = uncertaintyModel != null ? uncertaintyModel : DynamicUncertaintyModel.defaultModel();
        this.projector = projector != null
                ? projector
                : new Trajectory4DProjector(this.uncertaintyModel, new AltitudeReturnForecastPolicy(this.uncertaintyModel));
    }

    public BaselineTrajectoryCache buildBaselineTrajectoryCache(
            List<AgentState> states, int horizonSec, int stepSec, List<WindObservation> windReports) {
        int n = states.size();
        int steps = Math.max(1, horizonSec / stepSec);
        int frameCount = steps + 1;
        EnuFrame frame = EnuFrame.fromStates(states);
        double[] winds = projector.computeObjectWinds(states, windReports);
        double maxWind = Trajectory4DProjector.maxWind(winds);

        double[] xs = new double[frameCount * n];
        double[] ys = new double[frameCount * n];
        double[] zs = new double[frameCount * n];
        boolean[] terminal = new boolean[frameCount * n];
        boolean[] manned = new boolean[n];
        String[] ids = new String[n];
        Map<String, Integer> indexById = new HashMap<>(n * 2);
        MutableAgentCursor[] cursors = new MutableAgentCursor[n];
        for (int k = 0; k < n; k++) {
            AgentState s = states.get(k);
            ids[k] = s.object().id();
            manned[k] = "manned".equals(s.object().kind());
            indexById.put(ids[k], k);
            cursors[k] = MutableAgentCursor.fromState(s, frame);
        }

        for (int i = 0; i <= steps; i++) {
            int base = i * n;
            for (int k = 0; k < n; k++) {
                MutableAgentCursor c = cursors[k];
                xs[base + k] = c.x;
                ys[base + k] = c.y;
                zs[base + k] = c.z;
                terminal[base + k] = c.isTerminalGround();
            }
            if (i < steps) {
                for (int k = 0; k < n; k++) cursors[k].step(stepSec);
            }
        }
        return indexBaselineCache(states, frame, n, steps, stepSec, xs, ys, zs, terminal, manned, ids, winds, maxWind, indexById);
    }

    public BaselineTrajectoryCache buildBaselineFromProjection(
            List<AgentState> states,
            int horizonSec,
            int stepSec,
            List<WindObservation> windReports,
            ProjectedKinematics kinematics) {
        if (kinematics == null || kinematics.n() != states.size() || stepSec <= 0) {
            return buildBaselineTrajectoryCache(states, horizonSec, stepSec, windReports);
        }
        int n = states.size();
        int steps = Math.max(1, horizonSec / stepSec);
        int ratio = (kinematics.stepSec() % stepSec == 0) ? (kinematics.stepSec() / stepSec) : 0;
        int requiredCoarse = ratio > 0 ? (steps + ratio - 1) / ratio : Integer.MAX_VALUE;
        boolean canReuseCoarse = ratio > 0 && requiredCoarse <= kinematics.steps();

        double[] xs = new double[(steps + 1) * n];
        double[] ys = new double[(steps + 1) * n];
        double[] zs = new double[(steps + 1) * n];
        boolean[] terminal = new boolean[(steps + 1) * n];
        Map<String, Integer> indexById = new HashMap<>(n * 2);
        String[] ids = kinematics.ids();
        EnuFrame frame = kinematics.frame();

        for (int k = 0; k < n; k++) {
            indexById.put(ids[k], k);
            if (canReuseCoarse && kinematics.linearThroughStep()[k] >= requiredCoarse) {
                populateLinearAgent(k, n, steps, ratio, requiredCoarse, kinematics, xs, ys, zs, terminal);
            } else {
                MutableAgentCursor c = MutableAgentCursor.fromState(states.get(k), frame);
                for (int i = 0; i <= steps; i++) {
                    int pos = i * n + k;
                    xs[pos] = c.x; ys[pos] = c.y; zs[pos] = c.z;
                    terminal[pos] = c.isTerminalGround();
                    if (i < steps) c.step(stepSec);
                }
            }
        }
        return indexBaselineCache(states, frame, n, steps, stepSec, xs, ys, zs, terminal,
                kinematics.manned(), ids, kinematics.winds(), kinematics.maxWindMs(), indexById);
    }

    private static void populateLinearAgent(
            int k, int n, int steps, int ratio, int requiredCoarse, ProjectedKinematics src,
            double[] xs, double[] ys, double[] zs, boolean[] terminal) {
        double[] sxs = src.xs(), sys = src.ys(), szs = src.zs();
        boolean[] sterm = src.terminal();
        double invRatio = 1.0 / ratio;
        for (int ci = 0; ci < requiredCoarse; ci++) {
            int c0 = ci * n + k;
            int c1 = (ci + 1) * n + k;
            double ax = sxs[c0], ay = sys[c0], az = szs[c0];
            double dx = (sxs[c1] - ax) * invRatio;
            double dy = (sys[c1] - ay) * invRatio;
            double dz = (szs[c1] - az) * invRatio;
            boolean termVal = sterm[c0];
            int fineBase = ci * ratio;
            for (int r = 0; r < ratio; r++) {
                int fi = fineBase + r;
                if (fi > steps) break;
                int pos = fi * n + k;
                xs[pos] = ax + dx * r;
                ys[pos] = ay + dy * r;
                zs[pos] = az + dz * r;
                terminal[pos] = termVal;
            }
        }
        int lastFine = requiredCoarse * ratio;
        if (lastFine == steps) {
            int cEnd = requiredCoarse * n + k;
            int pos = steps * n + k;
            xs[pos] = sxs[cEnd]; ys[pos] = sys[cEnd]; zs[pos] = szs[cEnd];
            terminal[pos] = sterm[cEnd];
        }
    }

    private static BaselineTrajectoryCache indexBaselineCache(
            List<AgentState> states, EnuFrame frame, int n, int steps, int stepSec,
            double[] xs, double[] ys, double[] zs, boolean[] terminal, boolean[] manned,
            String[] ids, double[] winds, double maxWind, Map<String, Integer> indexById) {
        double[] segMinX = new double[steps * n], segMaxX = new double[steps * n];
        int[] sortedIdx = new int[steps * n];
        double[] prefixMaxX = new double[steps * n];
        int[] order = new int[n];
        for (int k = 0; k < n; k++) order[k] = k;

        for (int i = 0; i < steps; i++) {
            int b0 = i * n, b1 = (i + 1) * n;
            for (int k = 0; k < n; k++) {
                double x0 = xs[b0 + k], x1 = xs[b1 + k];
                segMinX[b0 + k] = Math.min(x0, x1);
                segMaxX[b0 + k] = terminal[b0 + k] ? Double.NEGATIVE_INFINITY : Math.max(x0, x1);
            }
            for (int p = 1; p < n; p++) {
                int keyIdx = order[p];
                double keyVal = segMinX[b0 + keyIdx];
                int q = p - 1;
                while (q >= 0 && segMinX[b0 + order[q]] > keyVal) {
                    order[q + 1] = order[q];
                    q--;
                }
                order[q + 1] = keyIdx;
            }
            double runningMax = Double.NEGATIVE_INFINITY;
            for (int p = 0; p < n; p++) {
                int k = order[p];
                sortedIdx[b0 + p] = k;
                double mx = segMaxX[b0 + k];
                if (mx > runningMax) runningMax = mx;
                prefixMaxX[b0 + p] = runningMax;
            }
        }

        return new BaselineTrajectoryCache(
                states, frame, n, steps, stepSec, xs, ys, zs, terminal, manned, ids, winds, maxWind,
                indexById, segMinX, segMaxX, sortedIdx, prefixMaxX);
    }

    public CandidateDeltaResult evaluateCandidateDelta(
            BaselineTrajectoryCache baseline,
            int targetIdx,
            AgentState maneuveredState,
            int simHorizonSec,
            int pairAIdx,
            int pairBIdx,
            double horizThresholdM,
            double fallbackVertSepM) {
        if (baseline == null || targetIdx < 0 || targetIdx >= baseline.n || maneuveredState == null) {
            return new CandidateDeltaResult(true, 0, 0.0, fallbackVertSepM);
        }
        int n = baseline.n;
        int evalSteps = Math.min(baseline.steps, Math.max(1, simHorizonSec / baseline.stepSec));
        int stepSec = baseline.stepSec;
        int partnerIdx = (targetIdx == pairAIdx) ? pairBIdx : pairAIdx;
        MutableAgentCursor selfCursor = MutableAgentCursor.fromState(maneuveredState, baseline.frame);
        double selfWind = baseline.winds[targetIdx];
        boolean selfManned = selfCursor.manned;

        boolean clearedPrimary = true;
        boolean[] secondaryConflicted = new boolean[n];
        int secondaryCount = 0;
        double minPairHorizSep = Double.MAX_VALUE;
        double minVertDuringProx = Double.MAX_VALUE;

        for (int i = 0; i < evalSteps; i++) {
            int t0 = i * stepSec;
            int b0 = i * n, b1 = (i + 1) * n;
            double sx0 = selfCursor.x, sy0 = selfCursor.y, sz0 = selfCursor.z;
            boolean sTerm0 = selfCursor.isTerminalGround();
            selfCursor.step(stepSec);
            double sx1 = selfCursor.x, sy1 = selfCursor.y, sz1 = selfCursor.z;

            if (partnerIdx >= 0 && partnerIdx < n && partnerIdx != targetIdx) {
                double px0 = baseline.xs[b0 + partnerIdx], py0 = baseline.ys[b0 + partnerIdx], pz0 = baseline.zs[b0 + partnerIdx];
                double px1 = baseline.xs[b1 + partnerIdx], py1 = baseline.ys[b1 + partnerIdx], pz1 = baseline.zs[b1 + partnerIdx];
                double rx = px0 - sx0, ry = py0 - sy0;
                double drx = (px1 - px0) - (sx1 - sx0), dry = (py1 - py0) - (sy1 - sy0);
                double vSq = drx * drx + dry * dry;
                double sH = vSq > 1e-9 ? Math.max(0.0, Math.min(1.0, -(rx * drx + ry * dry) / vSq)) : 0.0;
                double horizAtMin = Math.hypot(rx + sH * drx, ry + sH * dry);
                if (horizAtMin < minPairHorizSep) minPairHorizSep = horizAtMin;
                if (horizAtMin < horizThresholdM) {
                    double vSepAtMin = Math.abs((pz0 + sH * (pz1 - pz0)) - (sz0 + sH * (sz1 - sz0)));
                    if (vSepAtMin < minVertDuringProx) minVertDuringProx = vSepAtMin;
                }
                if (clearedPrimary && !sTerm0 && !baseline.terminal[b0 + partnerIdx]
                        && !(selfManned && baseline.manned[partnerIdx])
                        && projector.hasContinuousSubIntervalConflict(
                                sx0, sy0, sz0, sx1, sy1, sz1, px0, py0, pz0, px1, py1, pz1,
                                t0, stepSec, Math.max(selfWind, baseline.winds[partnerIdx]))) {
                    clearedPrimary = false;
                }
            }
            if (sTerm0) continue;

            double maxH = uncertaintyModel.horizontalThresholdM(t0 + stepSec, baseline.maxWindMs);
            double vHi = uncertaintyModel.verticalThresholdM(t0 + stepSec);
            double qMinX = Math.min(sx0, sx1) - maxH, qMaxX = Math.max(sx0, sx1) + maxH;
            double qMinY = Math.min(sy0, sy1) - maxH, qMaxY = Math.max(sy0, sy1) + maxH;
            double qMinZ = Math.min(sz0, sz1) - vHi, qMaxZ = Math.max(sz0, sz1) + vHi;

            int lo = 0, hi = n - 1, upper = -1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (baseline.segMinX[b0 + baseline.sortedIdx[b0 + mid]] <= qMaxX) {
                    upper = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            for (int p = upper; p >= 0; p--) {
                if (baseline.prefixMaxX[b0 + p] < qMinX) break;
                int b = baseline.sortedIdx[b0 + p];
                if (b == targetIdx || b == partnerIdx || secondaryConflicted[b]
                        || baseline.terminal[b0 + b] || (selfManned && baseline.manned[b])) continue;
                double bx0, bx1;
                if (baseline.segMaxX[b0 + b] < qMinX) continue;
                double by0 = baseline.ys[b0 + b], by1 = baseline.ys[b1 + b];
                if (Math.max(by0, by1) < qMinY || Math.min(by0, by1) > qMaxY) continue;
                double bz0 = baseline.zs[b0 + b], bz1 = baseline.zs[b1 + b];
                if (Math.max(bz0, bz1) < qMinZ || Math.min(bz0, bz1) > qMaxZ) continue;
                bx0 = baseline.xs[b0 + b];
                bx1 = baseline.xs[b1 + b];
                if (projector.hasContinuousSubIntervalConflict(
                        sx0, sy0, sz0, sx1, sy1, sz1,
                        bx0, by0, bz0, bx1, by1, bz1,
                        t0, stepSec, Math.max(selfWind, baseline.winds[b]))) {
                    secondaryConflicted[b] = true;
                    secondaryCount++;
                }
            }
        }

        return new CandidateDeltaResult(
                clearedPrimary, secondaryCount,
                minPairHorizSep == Double.MAX_VALUE ? 0.0 : minPairHorizSep,
                minVertDuringProx == Double.MAX_VALUE ? fallbackVertSepM : minVertDuringProx);
    }

    public boolean isSingleAgentClearOfConflicts(
            List<AgentState> states, AgentState modifiedSelf, int selfIdx,
            int horizonSec, int stepSec, List<WindObservation> windReports) {
        int n = states.size();
        if (n < 2) return true;
        int steps = Math.max(1, horizonSec / stepSec);
        double[] winds = projector.computeObjectWinds(states, windReports);
        EnuFrame frame = EnuFrame.fromStates(states);
        MutableAgentCursor[] cursors = new MutableAgentCursor[n];
        for (int k = 0; k < n; k++) {
            cursors[k] = MutableAgentCursor.fromState(k == selfIdx ? modifiedSelf : states.get(k), frame);
        }
        MutableAgentCursor self = cursors[selfIdx];
        double[] prevX = new double[n], prevY = new double[n], prevZ = new double[n];
        boolean[] prevTerm = new boolean[n];
        for (int k = 0; k < n; k++) {
            prevX[k] = cursors[k].x;
            prevY[k] = cursors[k].y;
            prevZ[k] = cursors[k].z;
            prevTerm[k] = cursors[k].isTerminalGround();
        }
        for (int i = 0; i < steps; i++) {
            int t0 = i * stepSec;
            double sx0 = prevX[selfIdx], sy0 = prevY[selfIdx], sz0 = prevZ[selfIdx];
            boolean sTerm0 = prevTerm[selfIdx];
            self.step(stepSec);
            double sx1 = self.x, sy1 = self.y, sz1 = self.z;
            double vHi = uncertaintyModel.verticalThresholdM(t0 + stepSec);
            double sMinZ = Math.min(sz0, sz1) - vHi, sMaxZ = Math.max(sz0, sz1) + vHi;
            for (int k = 0; k < n; k++) {
                if (k == selfIdx) continue;
                MutableAgentCursor other = cursors[k];
                double ox0 = prevX[k], oy0 = prevY[k], oz0 = prevZ[k];
                boolean oTerm0 = prevTerm[k];
                other.step(stepSec);
                double ox1 = other.x, oy1 = other.y, oz1 = other.z;
                if (!sTerm0 && !oTerm0 && !(self.manned && other.manned)
                        && Math.max(oz0, oz1) >= sMinZ && Math.min(oz0, oz1) <= sMaxZ) {
                    double pairWind = Math.max(winds[selfIdx], winds[k]);
                    double hHi = uncertaintyModel.horizontalThresholdM(t0 + stepSec, pairWind);
                    if (Math.max(ox0, ox1) >= Math.min(sx0, sx1) - hHi
                            && Math.min(ox0, ox1) <= Math.max(sx0, sx1) + hHi
                            && Math.max(oy0, oy1) >= Math.min(sy0, sy1) - hHi
                            && Math.min(oy0, oy1) <= Math.max(sy0, sy1) + hHi
                            && projector.hasContinuousSubIntervalConflict(
                                    sx0, sy0, sz0, sx1, sy1, sz1, ox0, oy0, oz0, ox1, oy1, oz1,
                                    t0, stepSec, pairWind)) {
                        return false;
                    }
                }
                prevX[k] = ox1;
                prevY[k] = oy1;
                prevZ[k] = oz1;
                prevTerm[k] = other.isTerminalGround();
            }
            prevX[selfIdx] = sx1;
            prevY[selfIdx] = sy1;
            prevZ[selfIdx] = sz1;
            prevTerm[selfIdx] = self.isTerminalGround();
        }
        return true;
    }
}
