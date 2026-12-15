package com.utm.intelligence.foresight.domain.model;

import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;

import java.util.List;

public final class MutableAgentCursor {

    public double x;
    public double y;
    public double z;
    public double speedMps;
    public double vertSpeedMps;
    public double headingDeg;
    public double sinH;
    public double cosH;
    public boolean trigValid;
    public boolean hasTargetAlt;
    public double targetAlt;
    public int remainingHoldSec;
    public double resumeHeadingDeg;
    public double resumeSpeedMps;
    public int pendingAltDelaySec;
    public boolean hasPendingTargetAlt;
    public double pendingTargetAlt;
    public int remainingSpeedSec;
    public final boolean manned;
    public final double[] wpX;
    public final double[] wpY;
    public final int wpCount;
    public int wpIdx;

    private MutableAgentCursor(
            double x, double y, double z,
            double speedMps, double vertSpeedMps, double headingDeg,
            boolean hasTargetAlt, double targetAlt,
            int remainingHoldSec, double resumeHeadingDeg, double resumeSpeedMps,
            int pendingAltDelaySec, boolean hasPendingTargetAlt, double pendingTargetAlt,
            int remainingSpeedSec, boolean manned,
            double[] wpX, double[] wpY, int wpCount) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.speedMps = speedMps;
        this.vertSpeedMps = vertSpeedMps;
        this.headingDeg = headingDeg;
        this.hasTargetAlt = hasTargetAlt;
        this.targetAlt = targetAlt;
        this.remainingHoldSec = remainingHoldSec;
        this.resumeHeadingDeg = resumeHeadingDeg;
        this.resumeSpeedMps = resumeSpeedMps;
        this.pendingAltDelaySec = pendingAltDelaySec;
        this.hasPendingTargetAlt = hasPendingTargetAlt;
        this.pendingTargetAlt = pendingTargetAlt;
        this.remainingSpeedSec = remainingSpeedSec;
        this.manned = manned;
        this.wpX = wpX;
        this.wpY = wpY;
        this.wpCount = wpCount;
        this.wpIdx = 0;
    }

    public static MutableAgentCursor fromState(AgentState state, EnuFrame frame) {
        ForesightAgent o = state.object();
        List<GeoPoint> wps = state.remainingWaypoints();
        int count = wps != null ? wps.size() : 0;
        double[] wx = null;
        double[] wy = null;
        if (count > 0) {
            wx = new double[count];
            wy = new double[count];
            for (int i = 0; i < count; i++) {
                GeoPoint wp = wps.get(i);
                wx[i] = frame.toX(wp.lon());
                wy[i] = frame.toY(wp.lat());
            }
        }
        return new MutableAgentCursor(
                frame.toX(o.lon()),
                frame.toY(o.lat()),
                o.altitudeM(),
                o.speedMps(),
                o.verticalSpeedMps(),
                o.headingDeg(),
                state.targetAltitudeM() != null,
                state.targetAltitudeM() != null ? state.targetAltitudeM() : 0.0,
                state.remainingHoldSec(),
                state.resumeHeadingDeg(),
                state.resumeSpeedMps(),
                state.pendingAltitudeDelaySec(),
                state.pendingTargetAltitudeM() != null,
                state.pendingTargetAltitudeM() != null ? state.pendingTargetAltitudeM() : 0.0,
                state.remainingSpeedSec(),
                "manned".equals(o.kind()),
                wx, wy, count);
    }

    public boolean isTerminalGround() {
        return !manned && speedMps <= 0.5 && z <= 15.0 && remainingHoldSec <= 0 && wpIdx >= wpCount;
    }

    public void step(int stepSec) {
        boolean activatePendingAltNow = false;
        boolean oldHasTargetAlt = hasTargetAlt;
        double oldTargetAlt = targetAlt;
        if (pendingAltDelaySec > 0 && hasPendingTargetAlt) {
            pendingAltDelaySec = Math.max(0, pendingAltDelaySec - stepSec);
            if (pendingAltDelaySec == 0) {
                hasTargetAlt = true;
                targetAlt = pendingTargetAlt;
                hasPendingTargetAlt = false;
                activatePendingAltNow = true;
            }
        }

        boolean restoreSpeedNow = false;
        if (remainingSpeedSec > 0) {
            remainingSpeedSec = Math.max(0, remainingSpeedSec - stepSec);
            if (remainingSpeedSec == 0) {
                restoreSpeedNow = true;
            }
        }

        if (remainingHoldSec > 0) {
            remainingHoldSec = Math.max(0, remainingHoldSec - stepSec);
            if (remainingHoldSec == 0) {
                speedMps = resumeSpeedMps;
                vertSpeedMps = 0.0;
                if (wpIdx < wpCount) {
                    double dx = wpX[wpIdx] - x;
                    double dy = wpY[wpIdx] - y;
                    headingDeg = (Math.toDegrees(Math.atan2(dx, dy)) + 360.0) % 360.0;
                    resumeHeadingDeg = headingDeg;
                } else {
                    headingDeg = resumeHeadingDeg;
                }
                trigValid = false;
            }
            return;
        }

        if (wpIdx >= wpCount) {
            advanceDeadReckoning(stepSec);
            advanceAltitudeInPlace(stepSec, oldHasTargetAlt, oldTargetAlt);
            applyPendingVerticalRate(activatePendingAltNow);
            if (restoreSpeedNow) {
                speedMps = resumeSpeedMps;
            }
            return;
        }

        if (speedMps <= 0.05) {
            if (speedMps > 0.0) {
                advanceDeadReckoning(stepSec);
            }
            advanceAltitudeInPlace(stepSec, oldHasTargetAlt, oldTargetAlt);
            applyPendingVerticalRate(activatePendingAltNow);
            return;
        }

        advanceAltitudeInPlace(stepSec, oldHasTargetAlt, oldTargetAlt);
        double remDist = speedMps * stepSec;
        while (remDist > 0.01 && wpIdx < wpCount) {
            double dx = wpX[wpIdx] - x;
            double dy = wpY[wpIdx] - y;
            double distToTarget = Math.hypot(dx, dy);
            if (distToTarget <= remDist) {
                x = wpX[wpIdx];
                y = wpY[wpIdx];
                remDist -= distToTarget;
                wpIdx++;
                if (wpIdx >= wpCount) {
                    speedMps = 0.0;
                    vertSpeedMps = 0.0;
                    break;
                }
            } else {
                double inv = remDist / distToTarget;
                x += dx * inv;
                y += dy * inv;
                trigValid = false;
                remDist = 0.0;
            }
        }

        if (speedMps > 0.05) {
            applyPendingVerticalRate(activatePendingAltNow);
            if (restoreSpeedNow) {
                speedMps = resumeSpeedMps;
            }
        }
    }

    private void advanceDeadReckoning(int stepSec) {
        if (!trigValid) {
            double rad = Math.toRadians(headingDeg);
            sinH = Math.sin(rad);
            cosH = Math.cos(rad);
            trigValid = true;
        }
        double dist = speedMps * stepSec;
        x += sinH * dist;
        y += cosH * dist;
    }

    private void applyPendingVerticalRate(boolean activatePendingAltNow) {
        if (activatePendingAltNow && hasTargetAlt) {
            double diff = targetAlt - z;
            vertSpeedMps = Math.abs(diff) > 1.0
                    ? (diff > 0.0
                            ? ForesightConstants.ALTITUDE_TACTICAL_CLIMB_RATE_MPS
                            : -ForesightConstants.ALTITUDE_TACTICAL_DESCENT_RATE_MPS)
                    : 0.0;
        }
    }

    private void advanceAltitudeInPlace(int stepSec, boolean useTarget, double tgt) {
        double rawAlt = z + vertSpeedMps * stepSec;
        if (!useTarget || Math.abs(vertSpeedMps) < 1e-4) {
            z = rawAlt;
            return;
        }
        if (vertSpeedMps > 0.0 && z <= tgt + 0.5 && rawAlt >= tgt) {
            z = tgt;
            vertSpeedMps = 0.0;
        } else if (vertSpeedMps < 0.0 && z >= tgt - 0.5 && rawAlt <= tgt) {
            z = tgt;
            vertSpeedMps = 0.0;
        } else {
            z = rawAlt;
        }
    }
}
