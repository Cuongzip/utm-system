package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.model.EnuFrame;
import com.utm.safety.foresight.domain.model.ForesightConstants;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CpaBest;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.FrameAgentSnapshot;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.FrameSnapshot;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.TrajectoryProjectionResult;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.safety.foresight.domain.model.MutableAgentCursor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Trajectory4DProjector {

    public record ProjectedKinematics(
            EnuFrame frame, int n, int steps, int stepSec,
            double[] xs, double[] ys, double[] zs, boolean[] terminal,
            boolean[] manned, String[] ids, double[] winds, double maxWindMs, int[] linearThroughStep) {}

    public record AutoResolveProjection(TrajectoryProjectionResult result, ProjectedKinematics kinematics) {}

    private record PairHit(int firstIdx, int secondIdx, CpaBest best) {}

    private final DynamicUncertaintyModel uncertaintyModel;
    private final AltitudeReturnForecastPolicy altitudeReturnPolicy;

    public Trajectory4DProjector(
            DynamicUncertaintyModel uncertaintyModel,
            AltitudeReturnForecastPolicy altitudeReturnPolicy) {
        this.uncertaintyModel = uncertaintyModel != null ? uncertaintyModel : DynamicUncertaintyModel.defaultModel();
        this.altitudeReturnPolicy = altitudeReturnPolicy != null
                ? altitudeReturnPolicy
                : new AltitudeReturnForecastPolicy(this.uncertaintyModel);
    }

    public TrajectoryProjectionResult project(
            List<AgentState> initialStates, int horizonSec, int stepSec,
            boolean includeFrames, boolean includeAutoCountdown, boolean autoResolveEnabled,
            List<WindObservation> windReports, long nowMs) {
        if (!includeFrames) {
            return projectStreamingWithoutFrames(
                    initialStates, horizonSec, stepSec, includeAutoCountdown, autoResolveEnabled, windReports);
        }
        return projectFull(initialStates, horizonSec, stepSec, true, includeAutoCountdown,
                autoResolveEnabled, windReports, nowMs, false).result();
    }

    public AutoResolveProjection projectForAutoResolve(
            List<AgentState> initialStates, int horizonSec, int stepSec,
            boolean autoResolveEnabled, List<WindObservation> windReports, long nowMs) {
        return projectFull(initialStates, horizonSec, stepSec, false, true, autoResolveEnabled, windReports, nowMs, true);
    }

    private TrajectoryProjectionResult projectStreamingWithoutFrames(
            List<AgentState> initialStates, int horizonSec, int stepSec,
            boolean includeAutoCountdown, boolean autoResolveEnabled, List<WindObservation> windReports) {
        int n = initialStates.size();
        int steps = horizonSec / stepSec;
        if (n < 2 || steps <= 0) {
            return new TrajectoryProjectionResult(List.of(), List.of(), List.of());
        }
        double[] objectWindMs = computeObjectWinds(initialStates, windReports);
        double maxWindMs = maxWind(objectWindMs);
        EnuFrame frame = EnuFrame.fromStates(initialStates);

        String[] ids = new String[n];
        boolean[] manned = new boolean[n];
        MutableAgentCursor[] cursors = new MutableAgentCursor[n];
        double[] x0 = new double[n], y0 = new double[n], z0 = new double[n];
        double[] x1 = new double[n], y1 = new double[n], z1 = new double[n];
        boolean[] t0Flag = new boolean[n], t1Flag = new boolean[n];
        for (int k = 0; k < n; k++) {
            AgentState s = initialStates.get(k);
            ids[k] = s.object().id();
            manned[k] = "manned".equals(s.object().kind());
            MutableAgentCursor c = MutableAgentCursor.fromState(s, frame);
            cursors[k] = c;
            x0[k] = c.x; y0[k] = c.y; z0[k] = c.z;
            t0Flag[k] = c.isTerminalGround();
        }

        int[] order = n > 12 ? initOrder(n) : null;
        double[] minX = new double[n], maxX = new double[n], minY = new double[n],
                maxY = new double[n], minZ = new double[n], maxZ = new double[n];
        Map<Long, PairHit> bestByPair = null;

        for (int i = 0; i < steps; i++) {
            for (int k = 0; k < n; k++) {
                MutableAgentCursor c = cursors[k];
                c.step(stepSec);
                x1[k] = c.x; y1[k] = c.y; z1[k] = c.z;
                t1Flag[k] = c.isTerminalGround();
                minX[k] = Math.min(x0[k], x1[k]); maxX[k] = Math.max(x0[k], x1[k]);
                minY[k] = Math.min(y0[k], y1[k]); maxY[k] = Math.max(y0[k], y1[k]);
                minZ[k] = Math.min(z0[k], z1[k]); maxZ[k] = Math.max(z0[k], z1[k]);
            }
            bestByPair = scanStepInterval(
                    n, i * stepSec, stepSec, maxWindMs, ids, manned, t0Flag, objectWindMs, frame,
                    x0, y0, z0, x1, y1, z1, minX, maxX, minY, maxY, minZ, maxZ, order, bestByPair);
            double[] tmpX = x0; x0 = x1; x1 = tmpX;
            double[] tmpY = y0; y0 = y1; y1 = tmpY;
            double[] tmpZ = z0; z0 = z1; z1 = tmpZ;
            boolean[] tmpT = t0Flag; t0Flag = t1Flag; t1Flag = tmpT;
        }
        return new TrajectoryProjectionResult(
                List.of(), List.of(), buildConflicts(initialStates, bestByPair, includeAutoCountdown, autoResolveEnabled));
    }

    private AutoResolveProjection projectFull(
            List<AgentState> initialStates, int horizonSec, int stepSec,
            boolean includeFrames, boolean includeAutoCountdown, boolean autoResolveEnabled,
            List<WindObservation> windReports, long nowMs, boolean retainKinematics) {
        int n = initialStates.size();
        List<ForesightAgent> initialObjects = includeFrames ? new ArrayList<>(n) : List.of();
        double[] objectWindMs = computeObjectWinds(initialStates, windReports);
        double maxWindMs = maxWind(objectWindMs);
        int steps = horizonSec / stepSec;
        int frameCount = steps + 1;
        EnuFrame frame = EnuFrame.fromStates(initialStates);

        double[] xs = new double[frameCount * n], ys = new double[frameCount * n], zs = new double[frameCount * n];
        boolean[] term = new boolean[frameCount * n], manned = new boolean[n];
        String[] ids = new String[n];
        MutableAgentCursor[] cursors = new MutableAgentCursor[n];
        boolean[] stillLinear = retainKinematics ? new boolean[n] : null;
        int[] linearThroughStep = retainKinematics ? new int[n] : null;

        for (int k = 0; k < n; k++) {
            AgentState s = initialStates.get(k);
            ForesightAgent o = s.object();
            if (includeFrames) initialObjects.add(o);
            ids[k] = o.id();
            manned[k] = "manned".equals(o.kind());
            MutableAgentCursor c = MutableAgentCursor.fromState(s, frame);
            cursors[k] = c;
            if (retainKinematics) stillLinear[k] = isLinearEligible(c);
        }

        List<FrameSnapshot> frames = includeFrames ? new ArrayList<>(frameCount) : List.of();
        for (int i = 0; i <= steps; i++) {
            int base = i * n;
            List<FrameAgentSnapshot> frameObjs = includeFrames ? new ArrayList<>(n) : null;
            for (int k = 0; k < n; k++) {
                MutableAgentCursor c = cursors[k];
                xs[base + k] = c.x; ys[base + k] = c.y; zs[base + k] = c.z;
                term[base + k] = c.isTerminalGround();
                if (frameObjs != null) frameObjs.add(new FrameAgentSnapshot(ids[k], frame.toLat(c.y), frame.toLon(c.x), c.z));
            }
            if (frameObjs != null) frames.add(new FrameSnapshot(i * stepSec, frameObjs));
            if (i < steps) advanceCursors(cursors, stepSec, i + 1, stillLinear, linearThroughStep);
        }

        Map<Long, PairHit> bestByPair = detectPairwiseConflicts(
                n, steps, stepSec, maxWindMs, ids, manned, term, objectWindMs, frame, xs, ys, zs);
        if (includeFrames) {
            altitudeReturnPolicy.applyForecastAltitudeReturnToCruise(
                    initialStates, frames, xs, ys, zs, manned, stepSec, objectWindMs, nowMs);
        }
        TrajectoryProjectionResult result = new TrajectoryProjectionResult(
                initialObjects, frames, buildConflicts(initialStates, bestByPair, includeAutoCountdown, autoResolveEnabled));
        ProjectedKinematics kinematics = retainKinematics
                ? new ProjectedKinematics(frame, n, steps, stepSec, xs, ys, zs, term, manned, ids,
                        objectWindMs, maxWindMs, linearThroughStep)
                : null;
        return new AutoResolveProjection(result, kinematics);
    }

    private static boolean isLinearEligible(MutableAgentCursor c) {
        return c.remainingHoldSec == 0 && c.pendingAltDelaySec == 0
                && c.remainingSpeedSec == 0 && !(c.speedMps <= 0.5 && Math.abs(c.vertSpeedMps) > 1e-4);
    }

    private static void advanceCursors(
            MutableAgentCursor[] cursors, int stepSec, int nextStep, boolean[] stillLinear, int[] linearThroughStep) {
        for (int k = 0; k < cursors.length; k++) {
            MutableAgentCursor c = cursors[k];
            if (stillLinear != null && stillLinear[k]) {
                int wpBefore = c.wpIdx;
                double spdBefore = c.speedMps, vzBefore = c.vertSpeedMps;
                c.step(stepSec);
                if (c.wpIdx != wpBefore || c.speedMps != spdBefore || c.vertSpeedMps != vzBefore
                        || (c.speedMps <= 0.5 && Math.abs(c.vertSpeedMps) > 1e-4)) stillLinear[k] = false;
                else linearThroughStep[k] = nextStep;
            } else {
                c.step(stepSec);
            }
        }
    }

    public boolean hasContinuousSubIntervalConflict(
            double xA0, double yA0, double zA0, double xA1, double yA1, double zA1,
            double xB0, double yB0, double zB0, double xB1, double yB1, double zB1,
            int t0, int stepSec, double pairWindMs) {
        return resolveSubIntervalConflictS(
                xA0, yA0, zA0, xA1, yA1, zA1, xB0, yB0, zB0, xB1, yB1, zB1,
                t0, stepSec, uncertaintyModel.verticalThresholdM(t0 + stepSec), pairWindMs) >= 0.0;
    }

    public double[] computeObjectWinds(List<AgentState> states, List<WindObservation> windReports) {
        double[] winds = new double[states.size()];
        if (windReports != null && !windReports.isEmpty()) {
            for (int idx = 0; idx < states.size(); idx++) {
                ForesightAgent o = states.get(idx).object();
                winds[idx] = uncertaintyModel.effectiveWindSpeedMs(o.lat(), o.lon(), windReports);
            }
        }
        return winds;
    }

    public static double maxWind(double[] winds) {
        double max = 0.0;
        for (double w : winds) if (w > max) max = w;
        return max;
    }

    private Map<Long, PairHit> detectPairwiseConflicts(
            int n, int steps, int stepSec, double maxWindMs, String[] ids, boolean[] manned,
            boolean[] term, double[] objectWindMs, EnuFrame frame, double[] xs, double[] ys, double[] zs) {
        if (n < 2) return null;
        int[] order = n > 12 ? initOrder(n) : null;
        double[] minX = new double[n], maxX = new double[n], minY = new double[n],
                maxY = new double[n], minZ = new double[n], maxZ = new double[n];
        double[] x0 = new double[n], y0 = new double[n], z0 = new double[n];
        double[] x1 = new double[n], y1 = new double[n], z1 = new double[n];
        boolean[] t0Flag = new boolean[n];
        Map<Long, PairHit> bestByPair = null;

        for (int i = 0; i < steps; i++) {
            int b0 = i * n, b1 = (i + 1) * n;
            System.arraycopy(xs, b0, x0, 0, n); System.arraycopy(ys, b0, y0, 0, n); System.arraycopy(zs, b0, z0, 0, n);
            System.arraycopy(xs, b1, x1, 0, n); System.arraycopy(ys, b1, y1, 0, n); System.arraycopy(zs, b1, z1, 0, n);
            System.arraycopy(term, b0, t0Flag, 0, n);
            for (int k = 0; k < n; k++) {
                minX[k] = Math.min(x0[k], x1[k]); maxX[k] = Math.max(x0[k], x1[k]);
                minY[k] = Math.min(y0[k], y1[k]); maxY[k] = Math.max(y0[k], y1[k]);
                minZ[k] = Math.min(z0[k], z1[k]); maxZ[k] = Math.max(z0[k], z1[k]);
            }
            bestByPair = scanStepInterval(
                    n, i * stepSec, stepSec, maxWindMs, ids, manned, t0Flag, objectWindMs, frame,
                    x0, y0, z0, x1, y1, z1, minX, maxX, minY, maxY, minZ, maxZ, order, bestByPair);
        }
        return bestByPair;
    }

    private Map<Long, PairHit> scanStepInterval(
            int n, int t0, int stepSec, double maxWindMs, String[] ids, boolean[] manned, boolean[] t0Flag,
            double[] objectWindMs, EnuFrame frame,
            double[] x0, double[] y0, double[] z0, double[] x1, double[] y1, double[] z1,
            double[] minX, double[] maxX, double[] minY, double[] maxY, double[] minZ, double[] maxZ,
            int[] order, Map<Long, PairHit> bestByPair) {
        double maxH = uncertaintyModel.horizontalThresholdM(t0 + stepSec, maxWindMs);
        double vHi = uncertaintyModel.verticalThresholdM(t0 + stepSec);
        if (n <= 12) {
            for (int a = 0; a < n; a++) {
                if (t0Flag[a]) continue;
                for (int b = a + 1; b < n; b++) {
                    if (t0Flag[b] || (manned[a] && manned[b])) continue;
                    if (minX[b] > maxX[a] + maxH || minX[a] > maxX[b] + maxH
                            || minY[b] > maxY[a] + maxH || minY[a] > maxY[b] + maxH
                            || minZ[b] > maxZ[a] + vHi || minZ[a] > maxZ[b] + vHi) continue;
                    bestByPair = recordSubIntervalCpa(a, b, ids, objectWindMs, frame,
                            x0[a], y0[a], z0[a], x1[a], y1[a], z1[a], x0[b], y0[b], z0[b], x1[b], y1[b], z1[b],
                            t0, stepSec, vHi, bestByPair);
                }
            }
        } else {
            sortByMinXInsertion(order, minX);
            for (int p = 0; p < n; p++) {
                int a = order[p];
                if (t0Flag[a]) continue;
                double reachX = maxX[a] + maxH;
                for (int q = p + 1; q < n; q++) {
                    int b = order[q];
                    if (minX[b] > reachX) break;
                    if (t0Flag[b] || (manned[a] && manned[b])) continue;
                    if (minY[b] > maxY[a] + maxH || minY[a] > maxY[b] + maxH
                            || minZ[b] > maxZ[a] + vHi || minZ[a] > maxZ[b] + vHi) continue;
                    bestByPair = recordSubIntervalCpa(a, b, ids, objectWindMs, frame,
                            x0[a], y0[a], z0[a], x1[a], y1[a], z1[a], x0[b], y0[b], z0[b], x1[b], y1[b], z1[b],
                            t0, stepSec, vHi, bestByPair);
                }
            }
        }
        return bestByPair;
    }

    private Map<Long, PairHit> recordSubIntervalCpa(
            int a, int b, String[] ids, double[] winds, EnuFrame frame,
            double xA0, double yA0, double zA0, double xA1, double yA1, double zA1,
            double xB0, double yB0, double zB0, double xB1, double yB1, double zB1,
            int t0, int stepSec, double vThreshHi, Map<Long, PairHit> bestByPair) {
        double sStar = resolveSubIntervalConflictS(
                xA0, yA0, zA0, xA1, yA1, zA1, xB0, yB0, zB0, xB1, yB1, zB1,
                t0, stepSec, vThreshHi, Math.max(winds[a], winds[b]));
        if (sStar < 0.0) return bestByPair;
        double cx = (xB0 - xA0) + sStar * ((xB1 - xB0) - (xA1 - xA0));
        double cy = (yB0 - yA0) + sStar * ((yB1 - yB0) - (yA1 - yA0));
        double horizM = Math.sqrt(cx * cx + cy * cy);
        boolean aFirst = ids[a].compareTo(ids[b]) <= 0;
        int first = aFirst ? a : b;
        int second = aFirst ? b : a;
        long key = (((long) first) << 32) | (second & 0xFFFFFFFFL);
        if (bestByPair == null) bestByPair = new LinkedHashMap<>(8);
        PairHit prev = bestByPair.get(key);
        if (prev == null || horizM < prev.best().sepM()) {
            double midX = 0.5 * ((xA0 + sStar * (xA1 - xA0)) + (xB0 + sStar * (xB1 - xB0)));
            double midY = 0.5 * ((yA0 + sStar * (yA1 - yA0)) + (yB0 + sStar * (yB1 - yB0)));
            double midZ = 0.5 * ((zA0 + sStar * (zA1 - zA0)) + (zB0 + sStar * (zB1 - zB0)));
            bestByPair.put(key, new PairHit(first, second, new CpaBest(
                    horizM, (int) Math.round(t0 + sStar * stepSec), frame.toLat(midY), frame.toLon(midX), midZ)));
        }
        return bestByPair;
    }

    private static List<ConflictSummary> buildConflicts(
            List<AgentState> initialStates, Map<Long, PairHit> bestByPair,
            boolean includeAutoCountdown, boolean autoResolveEnabled) {
        if (bestByPair == null || bestByPair.isEmpty()) return List.of();
        List<ConflictSummary> conflicts = new ArrayList<>(bestByPair.size());
        for (PairHit hit : bestByPair.values()) {
            ForesightAgent oa = initialStates.get(hit.firstIdx()).object();
            ForesightAgent ob = initialStates.get(hit.secondIdx()).object();
            CpaBest v = hit.best();
            Integer autoResolveInSec = null;
            if (includeAutoCountdown && autoResolveEnabled && v.tSec() <= ForesightConstants.AUTO_ACTIVATION_TCPA_SEC) {
                autoResolveInSec = Math.max(0, v.tSec() - ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC);
            }
            conflicts.add(new ConflictSummary(
                    "pc-" + oa.id() + "::" + ob.id(), v.tSec(), (int) Math.round(v.sepM()),
                    new GeoPoint(v.lat(), v.lon()), (int) Math.round(v.altM()),
                    oa.id(), oa.label(), ob.id(), ob.label(), autoResolveInSec));
        }
        return conflicts;
    }

    private double resolveSubIntervalConflictS(
            double xA0, double yA0, double zA0, double xA1, double yA1, double zA1,
            double xB0, double yB0, double zB0, double xB1, double yB1, double zB1,
            int t0, int stepSec, double vThreshHi, double pairWindMs) {
        double rx = xB0 - xA0, ry = yB0 - yA0, rz = zB0 - zA0;
        double drx = (xB1 - xB0) - (xA1 - xA0), dry = (yB1 - yB0) - (yA1 - yA0), drz = (zB1 - zB0) - (zA1 - zA0);
        double sZ0, sZ1;
        if (Math.abs(drz) <= 1e-9) {
            if (Math.abs(rz) >= vThreshHi) return -1.0;
            sZ0 = 0.0; sZ1 = 1.0;
        } else {
            double s1 = (-vThreshHi - rz) / drz, s2 = (vThreshHi - rz) / drz;
            sZ0 = Math.max(0.0, Math.min(s1, s2));
            sZ1 = Math.min(1.0, Math.max(s1, s2));
            if (sZ0 > sZ1) return -1.0;
        }
        double vSq = drx * drx + dry * dry;
        double sStar = vSq > 1e-9 ? Math.max(sZ0, Math.min(sZ1, -(rx * drx + ry * dry) / vSq)) : sZ0;
        int tRounded = (int) Math.round(t0 + sStar * stepSec);
        double vertThresh = uncertaintyModel.verticalThresholdM(tRounded);
        if (Math.abs(rz + sStar * drz) >= vertThresh) {
            if (Math.abs(drz) <= 1e-9) return -1.0;
            double r1 = (-vertThresh - rz) / drz, r2 = (vertThresh - rz) / drz;
            double rZ0 = Math.max(0.0, Math.min(r1, r2)), rZ1 = Math.min(1.0, Math.max(r1, r2));
            if (rZ0 >= rZ1) return -1.0;
            sStar = vSq > 1e-9 ? Math.max(rZ0, Math.min(rZ1, -(rx * drx + ry * dry) / vSq)) : rZ0;
            tRounded = (int) Math.round(t0 + sStar * stepSec);
            if (Math.abs(rz + sStar * drz) >= uncertaintyModel.verticalThresholdM(tRounded)) return -1.0;
        }
        double cx = rx + sStar * drx, cy = ry + sStar * dry;
        double horizThresh = uncertaintyModel.horizontalThresholdM(tRounded, pairWindMs);
        return (cx * cx + cy * cy) < horizThresh * horizThresh ? sStar : -1.0;
    }

    private static int[] initOrder(int n) {
        int[] order = new int[n];
        for (int k = 0; k < n; k++) order[k] = k;
        return order;
    }

    private static void sortByMinXInsertion(int[] order, double[] minX) {
        for (int i = 1; i < order.length; i++) {
            int keyIdx = order[i];
            double keyVal = minX[keyIdx];
            int j = i - 1;
            while (j >= 0 && minX[order[j]] > keyVal) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = keyIdx;
        }
    }
}
