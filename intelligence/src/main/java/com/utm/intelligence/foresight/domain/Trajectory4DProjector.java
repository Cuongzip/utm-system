package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.model.EnuFrame;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.CpaBest;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.FrameAgentSnapshot;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.FrameSnapshot;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.TrajectoryProjectionResult;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.intelligence.foresight.domain.model.MutableAgentCursor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Trajectory4DProjector {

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
            List<AgentState> initialStates,
            int horizonSec,
            int stepSec,
            boolean includeFrames,
            boolean includeAutoCountdown,
            boolean autoResolveEnabled,
            List<WindObservation> windReports,
            long nowMs) {
        int n = initialStates.size();
        List<ForesightAgent> initialObjects = includeFrames ? new ArrayList<>(n) : List.of();
        Map<String, ForesightAgent> byId = new LinkedHashMap<>(n * 2);
        for (AgentState s : initialStates) {
            ForesightAgent o = s.object();
            if (includeFrames) initialObjects.add(o);
            byId.put(o.id(), o);
        }

        double[] objectWindMs = computeObjectWinds(initialStates, windReports);
        double maxWindMs = maxWind(objectWindMs);
        int steps = horizonSec / stepSec;
        int frameCount = steps + 1;
        EnuFrame frame = EnuFrame.fromStates(initialStates);

        double[] xs = new double[frameCount * n];
        double[] ys = new double[frameCount * n];
        double[] zs = new double[frameCount * n];
        boolean[] term = new boolean[frameCount * n];
        boolean[] manned = new boolean[n];
        String[] ids = new String[n];
        MutableAgentCursor[] cursors = new MutableAgentCursor[n];
        for (int k = 0; k < n; k++) {
            AgentState s = initialStates.get(k);
            ids[k] = s.object().id();
            manned[k] = "manned".equals(s.object().kind());
            cursors[k] = MutableAgentCursor.fromState(s, frame);
        }

        List<FrameSnapshot> frames = includeFrames ? new ArrayList<>(frameCount) : List.of();
        for (int i = 0; i <= steps; i++) {
            int tSec = i * stepSec;
            int base = i * n;
            List<FrameAgentSnapshot> frameObjs = includeFrames ? new ArrayList<>(n) : null;
            for (int k = 0; k < n; k++) {
                MutableAgentCursor c = cursors[k];
                xs[base + k] = c.x;
                ys[base + k] = c.y;
                zs[base + k] = c.z;
                term[base + k] = c.isTerminalGround();
                if (frameObjs != null) {
                    frameObjs.add(new FrameAgentSnapshot(ids[k], frame.toLat(c.y), frame.toLon(c.x), c.z));
                }
            }
            if (frameObjs != null) frames.add(new FrameSnapshot(tSec, frameObjs));
            if (i < steps) {
                for (int k = 0; k < n; k++) cursors[k].step(stepSec);
            }
        }

        Map<String, CpaBest> bestByPair = detectPairwiseConflicts(
                n, steps, stepSec, maxWindMs, ids, manned, term, objectWindMs, frame, xs, ys, zs);

        if (includeFrames) {
            altitudeReturnPolicy.applyForecastAltitudeReturnToCruise(
                    initialStates, frames, xs, ys, zs, manned, stepSec, objectWindMs, nowMs);
        }

        List<ConflictSummary> conflicts = new ArrayList<>(bestByPair.size());
        for (Map.Entry<String, CpaBest> entry : bestByPair.entrySet()) {
            String[] pairIds = entry.getKey().split("::", 2);
            ForesightAgent oa = byId.get(pairIds[0]);
            ForesightAgent ob = byId.get(pairIds[1]);
            CpaBest v = entry.getValue();
            Integer autoResolveInSec = null;
            if (includeAutoCountdown && autoResolveEnabled && v.tSec() <= ForesightConstants.AUTO_ACTIVATION_TCPA_SEC) {
                autoResolveInSec = Math.max(0, v.tSec() - ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC);
            }
            conflicts.add(new ConflictSummary(
                    "pc-" + entry.getKey(), v.tSec(), (int) Math.round(v.sepM()),
                    new GeoPoint(v.lat(), v.lon()), (int) Math.round(v.altM()),
                    oa.id(), oa.label(), ob.id(), ob.label(), autoResolveInSec));
        }
        return new TrajectoryProjectionResult(initialObjects, frames, conflicts);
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

    private Map<String, CpaBest> detectPairwiseConflicts(
            int n, int steps, int stepSec, double maxWindMs, String[] ids, boolean[] manned,
            boolean[] term, double[] objectWindMs, EnuFrame frame, double[] xs, double[] ys, double[] zs) {
        Map<String, CpaBest> bestByPair = new LinkedHashMap<>();
        if (n < 2) return bestByPair;
        int[] order = new int[n];
        for (int k = 0; k < n; k++) order[k] = k;
        double[] minX = new double[n], maxX = new double[n], minY = new double[n],
                maxY = new double[n], minZ = new double[n], maxZ = new double[n];

        for (int i = 0; i < steps; i++) {
            int t0 = i * stepSec;
            int b0 = i * n, b1 = (i + 1) * n;
            double maxH = uncertaintyModel.horizontalThresholdM(t0 + stepSec, maxWindMs);
            double vHi = uncertaintyModel.verticalThresholdM(t0 + stepSec);
            for (int k = 0; k < n; k++) {
                minX[k] = Math.min(xs[b0 + k], xs[b1 + k]); maxX[k] = Math.max(xs[b0 + k], xs[b1 + k]);
                minY[k] = Math.min(ys[b0 + k], ys[b1 + k]); maxY[k] = Math.max(ys[b0 + k], ys[b1 + k]);
                minZ[k] = Math.min(zs[b0 + k], zs[b1 + k]); maxZ[k] = Math.max(zs[b0 + k], zs[b1 + k]);
            }
            if (n <= 12) {
                for (int a = 0; a < n; a++) {
                    if (term[b0 + a]) continue;
                    for (int b = a + 1; b < n; b++) {
                        if (term[b0 + b] || (manned[a] && manned[b])) continue;
                        if (minX[b] > maxX[a] + maxH || minX[a] > maxX[b] + maxH
                                || minY[b] > maxY[a] + maxH || minY[a] > maxY[b] + maxH
                                || minZ[b] > maxZ[a] + vHi || minZ[a] > maxZ[b] + vHi) continue;
                        recordSubIntervalCpa(a, b, ids, objectWindMs, frame,
                                xs[b0 + a], ys[b0 + a], zs[b0 + a], xs[b1 + a], ys[b1 + a], zs[b1 + a],
                                xs[b0 + b], ys[b0 + b], zs[b0 + b], xs[b1 + b], ys[b1 + b], zs[b1 + b],
                                t0, stepSec, vHi, bestByPair);
                    }
                }
            } else {
                sortByMinXInsertion(order, minX);
                for (int p = 0; p < n; p++) {
                    int a = order[p];
                    if (term[b0 + a]) continue;
                    double reachX = maxX[a] + maxH;
                    for (int q = p + 1; q < n; q++) {
                        int b = order[q];
                        if (minX[b] > reachX) break;
                        if (term[b0 + b] || (manned[a] && manned[b])) continue;
                        if (minY[b] > maxY[a] + maxH || minY[a] > maxY[b] + maxH
                                || minZ[b] > maxZ[a] + vHi || minZ[a] > maxZ[b] + vHi) continue;
                        recordSubIntervalCpa(a, b, ids, objectWindMs, frame,
                                xs[b0 + a], ys[b0 + a], zs[b0 + a], xs[b1 + a], ys[b1 + a], zs[b1 + a],
                                xs[b0 + b], ys[b0 + b], zs[b0 + b], xs[b1 + b], ys[b1 + b], zs[b1 + b],
                                t0, stepSec, vHi, bestByPair);
                    }
                }
            }
        }
        return bestByPair;
    }

    private void recordSubIntervalCpa(
            int a, int b, String[] ids, double[] winds, EnuFrame frame,
            double xA0, double yA0, double zA0, double xA1, double yA1, double zA1,
            double xB0, double yB0, double zB0, double xB1, double yB1, double zB1,
            int t0, int stepSec, double vThreshHi, Map<String, CpaBest> bestByPair) {
        double sStar = resolveSubIntervalConflictS(
                xA0, yA0, zA0, xA1, yA1, zA1, xB0, yB0, zB0, xB1, yB1, zB1,
                t0, stepSec, vThreshHi, Math.max(winds[a], winds[b]));
        if (sStar < 0.0) return;
        double cx = (xB0 - xA0) + sStar * ((xB1 - xB0) - (xA1 - xA0));
        double cy = (yB0 - yA0) + sStar * ((yB1 - yB0) - (yA1 - yA0));
        double horizM = Math.hypot(cx, cy);
        String key = ids[a].compareTo(ids[b]) <= 0 ? ids[a] + "::" + ids[b] : ids[b] + "::" + ids[a];
        CpaBest prev = bestByPair.get(key);
        if (prev == null || horizM < prev.sepM()) {
            double midX = 0.5 * ((xA0 + sStar * (xA1 - xA0)) + (xB0 + sStar * (xB1 - xB0)));
            double midY = 0.5 * ((yA0 + sStar * (yA1 - yA0)) + (yB0 + sStar * (yB1 - yB0)));
            double midZ = 0.5 * ((zA0 + sStar * (zA1 - zA0)) + (zB0 + sStar * (zB1 - zB0)));
            bestByPair.put(key, new CpaBest(
                    horizM, (int) Math.round(t0 + sStar * stepSec), frame.toLat(midY), frame.toLon(midX), midZ));
        }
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
