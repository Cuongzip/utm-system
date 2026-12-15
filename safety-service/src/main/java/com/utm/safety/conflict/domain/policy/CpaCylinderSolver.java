package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.starter.math.GeoMath;

import java.util.Locale;

public final class CpaCylinderSolver {

    private static final double RESUME_SAFE_HORIZ_BUFFER_M = 200.0;
    private static final double RESUME_CONVERGENCE_HORIZ_M = 150.0;
    private static final double RESUME_CONVERGENCE_LOOKAHEAD_SEC = 60.0;

    private CpaCylinderSolver() {
    }

    public record CylinderOverlap(boolean overlaps, double tIn, double tOut) {
    }

    public static CylinderOverlap solveCylinderOverlap(
            double rx, double ry, double rz, double vx, double vy, double vz,
            double horizRadiusM, double vertHalfHeightM, double lookaheadSec) {
        if (lookaheadSec <= 0.0 || horizRadiusM <= 0.0 || vertHalfHeightM <= 0.0) {
            return new CylinderOverlap(false, 0.0, 0.0);
        }
        double tHIn;
        double tHOut;
        double a = vx * vx + vy * vy;
        double c = rx * rx + ry * ry - horizRadiusM * horizRadiusM;
        if (a < 1e-6) {
            if (c >= 0.0) {
                return new CylinderOverlap(false, 0.0, 0.0);
            }
            tHIn = 0.0;
            tHOut = Double.POSITIVE_INFINITY;
        } else {
            double bHalf = rx * vx + ry * vy;
            double disc = bHalf * bHalf - a * c;
            if (disc <= 0.0) {
                return new CylinderOverlap(false, 0.0, 0.0);
            }
            double sqrtDisc = Math.sqrt(disc);
            tHIn = (-bHalf - sqrtDisc) / a;
            tHOut = (-bHalf + sqrtDisc) / a;
        }
        double tVIn;
        double tVOut;
        if (Math.abs(vz) < 1e-6) {
            if (Math.abs(rz) >= vertHalfHeightM) {
                return new CylinderOverlap(false, 0.0, 0.0);
            }
            tVIn = 0.0;
            tVOut = Double.POSITIVE_INFINITY;
        } else {
            double t1 = (-vertHalfHeightM - rz) / vz;
            double t2 = (vertHalfHeightM - rz) / vz;
            tVIn = Math.min(t1, t2);
            tVOut = Math.max(t1, t2);
        }
        double tIn = Math.max(0.0, Math.max(tHIn, tVIn));
        double tOut = Math.min(lookaheadSec, Math.min(tHOut, tVOut));
        return tIn < tOut ? new CylinderOverlap(true, tIn, tOut) : new CylinderOverlap(false, 0.0, 0.0);
    }

    public static boolean isLiveSeparationSafeForResume(TelemetrySample selfTel, TelemetrySample partnerTel) {
        if (selfTel == null || partnerTel == null
                || selfTel.latitude() == null || selfTel.longitude() == null
                || partnerTel.latitude() == null || partnerTel.longitude() == null) {
            return true;
        }
        Double partnerAlt = partnerTel.effectiveAltitudeM();
        String partnerMode = partnerTel.flightMode() != null ? partnerTel.flightMode().trim().toUpperCase(Locale.ROOT) : "";
        if ((partnerAlt != null && partnerAlt <= 5.0)
                || "LANDED".equals(partnerMode) || "IDLE".equals(partnerMode) || "EMERGENCY_STOP".equals(partnerMode)) {
            return true;
        }
        double midLatRad = Math.toRadians(0.5 * (selfTel.latitude() + partnerTel.latitude()));
        double dx = Math.toRadians(GeoMath.normalizeLongitudeDelta(partnerTel.longitude() - selfTel.longitude()))
                * GeoMath.EARTH_RADIUS_M * Math.cos(midLatRad);
        double dy = Math.toRadians(partnerTel.latitude() - selfTel.latitude()) * GeoMath.EARTH_RADIUS_M;
        if (Math.hypot(dx, dy) < RESUME_SAFE_HORIZ_BUFFER_M) {
            return false;
        }
        double speed1 = selfTel.speedMps() != null ? selfTel.speedMps() : 0.0;
        double speed2 = partnerTel.speedMps() != null ? partnerTel.speedMps() : 0.0;
        double heading1 = selfTel.headingDeg() != null ? selfTel.headingDeg() : 0.0;
        double heading2 = partnerTel.headingDeg() != null ? partnerTel.headingDeg() : 0.0;
        double dvx = speed2 * Math.sin(Math.toRadians(heading2)) - speed1 * Math.sin(Math.toRadians(heading1));
        double dvy = speed2 * Math.cos(Math.toRadians(heading2)) - speed1 * Math.cos(Math.toRadians(heading1));
        double vrelSq = dvx * dvx + dvy * dvy;
        if (vrelSq >= 1e-6) {
            double tcpa = -(dx * dvx + dy * dvy) / vrelSq;
            if (tcpa > 0.0 && tcpa <= RESUME_CONVERGENCE_LOOKAHEAD_SEC) {
                double dcpa = Math.hypot(dx + dvx * tcpa, dy + dvy * tcpa);
                return dcpa >= RESUME_CONVERGENCE_HORIZ_M;
            }
        }
        return true;
    }
}
