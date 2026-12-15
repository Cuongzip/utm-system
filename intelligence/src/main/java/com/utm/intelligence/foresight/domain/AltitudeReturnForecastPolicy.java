package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.FrameAgentSnapshot;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.FrameSnapshot;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;

import java.util.List;

public final class AltitudeReturnForecastPolicy {

    private final DynamicUncertaintyModel uncertaintyModel;

    public AltitudeReturnForecastPolicy(DynamicUncertaintyModel uncertaintyModel) {
        this.uncertaintyModel = uncertaintyModel != null ? uncertaintyModel : DynamicUncertaintyModel.defaultModel();
    }

    public void applyForecastAltitudeReturnToCruise(
            List<AgentState> initialStates,
            List<FrameSnapshot> frames,
            double[] xs,
            double[] ys,
            double[] zs,
            boolean[] manned,
            int stepSec,
            double[] objectWindMs,
            long nowMs) {
        if (initialStates == null || frames == null || frames.size() < 2) {
            return;
        }
        int objectCount = initialStates.size();
        int frameCount = frames.size();
        double[] otherReturnAlts = new double[objectCount];
        boolean[] hasOtherReturnAlt = new boolean[objectCount];
        for (int m = 0; m < objectCount; m++) {
            Double ra = initialStates.get(m).returnCruiseAltM();
            if (ra != null) {
                otherReturnAlts[m] = ra;
                hasOtherReturnAlt[m] = true;
            }
        }

        for (int k = 0; k < objectCount; k++) {
            AgentState init = initialStates.get(k);
            Double effectiveTargetAlt = init.pendingTargetAltitudeM() != null
                    ? init.pendingTargetAltitudeM()
                    : init.targetAltitudeM();
            Double returnAlt = init.returnCruiseAltM();
            if (effectiveTargetAlt == null || returnAlt == null || Math.abs(returnAlt - effectiveTargetAlt) <= 1.0) {
                continue;
            }
            int activationOffsetSec = Math.max(0, init.pendingAltitudeDelaySec());
            int minHoldSec = (int) ForesightConstants.ALTITUDE_RESUME_MIN_HOLD_SEC;
            if (activationOffsetSec > 0) {
                minHoldSec = activationOffsetSec + (int) ForesightConstants.ALTITUDE_RESUME_MIN_HOLD_SEC;
            } else if (init.maneuverStartedAtMs() != null) {
                long elapsedSec = Math.max(0L, (nowMs - init.maneuverStartedAtMs()) / 1000L);
                minHoldSec = (int) Math.max(0L, ForesightConstants.ALTITUDE_RESUME_MIN_HOLD_SEC - elapsedSec);
            }

            int returnStartIdx = findSafeReturnStartFrameIndexFast(
                    k, effectiveTargetAlt, returnAlt, minHoldSec,
                    objectCount, frameCount, xs, ys, zs, manned, otherReturnAlts, hasOtherReturnAlt,
                    stepSec, objectWindMs);
            if (returnStartIdx < 0 || returnStartIdx >= frameCount - 1) {
                continue;
            }

            double projAlt = zs[returnStartIdx * objectCount + k];
            for (int j = returnStartIdx + 1; j < frameCount; j++) {
                projAlt = stepReturnAltitude(projAlt, returnAlt, stepSec);
                zs[j * objectCount + k] = projAlt;
                FrameAgentSnapshot cur = frames.get(j).objects().get(k);
                frames.get(j).objects().set(k, new FrameAgentSnapshot(cur.id(), cur.lat(), cur.lon(), projAlt));
            }
        }
    }

    private int findSafeReturnStartFrameIndexFast(
            int k,
            double targetAlt,
            double returnAlt,
            int minHoldSec,
            int n,
            int frameCount,
            double[] xs,
            double[] ys,
            double[] zs,
            boolean[] manned,
            double[] otherReturnAlts,
            boolean[] hasOtherReturnAlt,
            int stepSec,
            double[] objectWindMs) {
        boolean selfManned = manned[k];
        double selfWind = objectWindMs[k];
        int endIdx = frameCount - 1;

        if (isHorizontallyConvergingAtFrameEnu(
                k, endIdx, returnAlt, n, frameCount, xs, ys, zs, manned, otherReturnAlts, hasOtherReturnAlt, stepSec)) {
            return -1;
        }

        boolean[] blockedAtReturn = new boolean[frameCount];
        for (int j = 0; j < frameCount; j++) {
            int tJ = j * stepSec;
            double vertBound = uncertaintyModel.verticalThresholdM(tJ) + 5.0;
            int base = j * n;
            double sx = xs[base + k];
            double sy = ys[base + k];
            for (int m = 0; m < n; m++) {
                if (m == k || (selfManned && manned[m])) {
                    continue;
                }
                boolean vertNear = Math.abs(returnAlt - zs[base + m]) < vertBound
                        || (hasOtherReturnAlt[m] && Math.abs(returnAlt - otherReturnAlts[m]) < vertBound);
                if (!vertNear) {
                    continue;
                }
                double reqHorizM = Math.max(
                        uncertaintyModel.horizontalThresholdM(tJ, Math.max(selfWind, objectWindMs[m])),
                        ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M);
                double dx = sx - xs[base + m];
                double dy = sy - ys[base + m];
                if (dx * dx + dy * dy < reqHorizM * reqHorizM) {
                    blockedAtReturn[j] = true;
                    break;
                }
            }
        }

        int lastBlocked = -1;
        for (int j = frameCount - 1; j >= 0; j--) {
            if (blockedAtReturn[j]) {
                lastBlocked = j;
                break;
            }
        }

        double rate = returnAlt > targetAlt
                ? ForesightConstants.ALTITUDE_TACTICAL_CLIMB_RATE_MPS
                : ForesightConstants.ALTITUDE_TACTICAL_DESCENT_RATE_MPS;
        int transitionFrames = (int) Math.ceil(Math.abs(returnAlt - targetAlt) / (rate * stepSec)) + 1;
        int minStartIdx = Math.max(0, lastBlocked);

        for (int i = minStartIdx; i < frameCount - 1; i++) {
            if (i * stepSec < minHoldSec) {
                continue;
            }
            double selfAltI = zs[i * n + k];
            if (Math.abs(selfAltI - targetAlt) > 1.5) {
                continue;
            }
            double stepDx = xs[(i + 1) * n + k] - xs[i * n + k];
            double stepDy = ys[(i + 1) * n + k] - ys[i * n + k];
            if (stepDx * stepDx + stepDy * stepDy < 1.0) {
                continue;
            }

            int checkLimit = Math.min(frameCount - 1, Math.max(lastBlocked, i + transitionFrames));
            double projAlt = selfAltI;
            boolean clear = true;
            for (int j = i; j <= checkLimit; j++) {
                if (j > i) {
                    projAlt = stepReturnAltitude(projAlt, returnAlt, stepSec);
                }
                if (j > lastBlocked && Math.abs(projAlt - returnAlt) <= 0.5) {
                    break;
                }
                int tJ = j * stepSec;
                double vertBound = uncertaintyModel.verticalThresholdM(tJ) + 5.0;
                int base = j * n;
                double sx = xs[base + k];
                double sy = ys[base + k];
                for (int m = 0; m < n; m++) {
                    if (m == k || (selfManned && manned[m])) {
                        continue;
                    }
                    boolean vertNear = Math.abs(projAlt - zs[base + m]) < vertBound
                            || (hasOtherReturnAlt[m] && Math.abs(projAlt - otherReturnAlts[m]) < vertBound);
                    if (!vertNear) {
                        continue;
                    }
                    double reqHorizM = Math.max(
                            uncertaintyModel.horizontalThresholdM(tJ, Math.max(selfWind, objectWindMs[m])),
                            ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M);
                    double dx = sx - xs[base + m];
                    double dy = sy - ys[base + m];
                    if (dx * dx + dy * dy < reqHorizM * reqHorizM) {
                        clear = false;
                        break;
                    }
                }
                if (!clear) {
                    break;
                }
            }
            if (!clear) {
                continue;
            }
            if (isHorizontallyConvergingAtFrameEnu(
                    k, i, returnAlt, n, frameCount, xs, ys, zs, manned, otherReturnAlts, hasOtherReturnAlt, stepSec)) {
                continue;
            }
            return i;
        }
        return -1;
    }

    private static boolean isHorizontallyConvergingAtFrameEnu(
            int k,
            int frameIdx,
            double returnAlt,
            int n,
            int frameCount,
            double[] xs,
            double[] ys,
            double[] zs,
            boolean[] manned,
            double[] otherReturnAlts,
            boolean[] hasOtherReturnAlt,
            int stepSec) {
        int prevIdx = frameIdx > 0 ? frameIdx - 1 : frameIdx;
        int nextIdx = frameIdx < frameCount - 1 ? frameIdx + 1 : frameIdx;
        double dt = Math.max(1, (nextIdx - prevIdx) * stepSec);
        int curBase = frameIdx * n;
        int prevBase = prevIdx * n;
        int nextBase = nextIdx * n;
        double sx = xs[curBase + k];
        double sy = ys[curBase + k];
        double svx = (xs[nextBase + k] - xs[prevBase + k]) / dt;
        double svy = (ys[nextBase + k] - ys[prevBase + k]) / dt;
        boolean selfManned = manned[k];
        double bufferSq = ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M
                * ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M;

        for (int m = 0; m < n; m++) {
            if (m == k || (selfManned && manned[m])) {
                continue;
            }
            boolean nearCruiseBand = Math.abs(zs[curBase + m] - returnAlt) <= 45.0
                    || (hasOtherReturnAlt[m] && Math.abs(otherReturnAlts[m] - returnAlt) <= 45.0);
            if (!nearCruiseBand) {
                continue;
            }
            double rx = xs[curBase + m] - sx;
            double ry = ys[curBase + m] - sy;
            if (rx * rx + ry * ry < bufferSq) {
                return true;
            }
            double dvx = (xs[nextBase + m] - xs[prevBase + m]) / dt - svx;
            double dvy = (ys[nextBase + m] - ys[prevBase + m]) / dt - svy;
            double vrelSq = dvx * dvx + dvy * dvy;
            if (vrelSq < 0.01) {
                continue;
            }
            double tcpa = -(rx * dvx + ry * dvy) / vrelSq;
            if (tcpa <= 0.0 || tcpa > ForesightConstants.ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC) {
                continue;
            }
            double cx = rx + dvx * tcpa;
            double cy = ry + dvy * tcpa;
            if (cx * cx + cy * cy < bufferSq) {
                return true;
            }
        }
        return false;
    }

    private static double stepReturnAltitude(double currentAlt, double returnAlt, int stepSec) {
        double diff = returnAlt - currentAlt;
        if (Math.abs(diff) <= 0.5) {
            return returnAlt;
        }
        double rate = diff > 0.0
                ? ForesightConstants.ALTITUDE_TACTICAL_CLIMB_RATE_MPS
                : -ForesightConstants.ALTITUDE_TACTICAL_DESCENT_RATE_MPS;
        return ForesightGeoMath.computeNextAltitudeValue(currentAlt, rate, stepSec, returnAlt);
    }
}
