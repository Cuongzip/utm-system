package com.utm.contracts.trajectory;

import com.utm.contracts.trajectory.Trajectory4DEngine.Trajectory4D;
import com.utm.contracts.trajectory.Trajectory4DEngine.Waypoint3D;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

final class TrajectorySegmentScratch {

    static final double EARTH_RADIUS_M = 6_371_000.0;
    static final int STRIDE = 12;
    static final int T_START = 0;
    static final int T_END = 1;
    static final int X0 = 2;
    static final int Y0 = 3;
    static final int Z0 = 4;
    static final int VX = 5;
    static final int VY = 6;
    static final int VZ = 7;
    static final int LAT0 = 8;
    static final int LON0 = 9;
    static final int VLAT = 10;
    static final int VLON = 11;

    record PreparedCandidate(
            Instant refTime,
            double refLat,
            double refLon,
            double metersPerLatDeg,
            double metersPerLonDeg,
            double[] segs,
            int segCount) {
    }

    double[] cumDist = new double[32];
    double[] segs = new double[32 * STRIDE];
    boolean hasWorst;
    double worstTime;
    double worstHoriz;
    double worstVert;
    double worstMetric;
    double worstMidLat;
    double worstMidLon;
    double worstMidAlt;

    double[] ensureCum(int size) {
        if (cumDist.length < size) {
            cumDist = new double[Math.max(size, cumDist.length * 2)];
        }
        return cumDist;
    }

    double[] ensureSegs(int count) {
        int needed = Math.max(1, count) * STRIDE;
        if (segs.length < needed) {
            segs = new double[Math.max(needed, segs.length * 2)];
        }
        return segs;
    }

    void resetWorst() {
        hasWorst = false;
    }

    static PreparedCandidate prepareCandidate(Trajectory4D candidate, TrajectoryAabbBounds bounds) {
        Instant refTime = candidate.startTime();
        double candEndSec = secondsBetween(refTime, candidate.endTime());
        double refLat = 0.5 * (bounds.minLat() + bounds.maxLat());
        double refLon = 0.5 * (bounds.minLon() + bounds.maxLon());
        double metersPerLatDeg = Math.toRadians(1.0) * EARTH_RADIUS_M;
        double metersPerLonDeg = metersPerLatDeg * Math.max(0.01, Math.cos(Math.toRadians(refLat)));

        List<Waypoint3D> points = candidate.waypoints();
        double[] cum = new double[points.size()];
        double totalDist = fillCumulativeDistances(points, cum);
        double[] segs = new double[Math.max(1, points.size() - 1) * STRIDE];
        int segCount = buildSegments(
                points, cum, totalDist, 0.0, candEndSec,
                refLat, refLon, metersPerLatDeg, metersPerLonDeg, segs);
        return new PreparedCandidate(refTime, refLat, refLon, metersPerLatDeg, metersPerLonDeg, segs, segCount);
    }

    static double fillCumulativeDistances(List<Waypoint3D> points, double[] cum) {
        int n = points.size();
        cum[0] = 0.0;
        for (int i = 1; i < n; i++) {
            Waypoint3D prev = points.get(i - 1);
            Waypoint3D cur = points.get(i);
            cum[i] = cum[i - 1] + haversineMeters(prev.lat(), prev.lon(), cur.lat(), cur.lon());
        }
        return cum[n - 1];
    }

    static int buildSegments(
            List<Waypoint3D> points,
            double[] cum,
            double totalDist,
            double startSec,
            double endSec,
            double refLat,
            double refLon,
            double metersPerLatDeg,
            double metersPerLonDeg,
            double[] out) {
        int n = points.size();
        double duration = endSec - startSec;
        if (n == 0 || duration <= 0.0) {
            return 0;
        }
        if (n == 1) {
            Waypoint3D p = points.get(0);
            writeSeg(out, 0, startSec, endSec,
                    normalizeDeltaLon(p.lon() - refLon) * metersPerLonDeg,
                    (p.lat() - refLat) * metersPerLatDeg, p.altitudeM(),
                    0.0, 0.0, 0.0, p.lat(), p.lon(), 0.0, 0.0);
            return 1;
        }
        if (totalDist <= 0.001) {
            return buildVerticalOrStaticSegments(
                    points, startSec, endSec, duration, refLat, refLon, metersPerLatDeg, metersPerLonDeg, out);
        }
        int count = 0;
        for (int i = 0; i < n - 1; i++) {
            if (cum[i + 1] - cum[i] <= 0.001) {
                continue;
            }
            double t0 = startSec + duration * (cum[i] / totalDist);
            double t1 = startSec + duration * (cum[i + 1] / totalDist);
            double dt = t1 - t0;
            if (dt <= 1e-9) {
                continue;
            }
            Waypoint3D p1 = points.get(i);
            Waypoint3D p2 = points.get(i + 1);
            double x0 = normalizeDeltaLon(p1.lon() - refLon) * metersPerLonDeg;
            double y0 = (p1.lat() - refLat) * metersPerLatDeg;
            double dLonStep = normalizeDeltaLon(p2.lon() - p1.lon());
            double x1 = x0 + dLonStep * metersPerLonDeg;
            double y1 = (p2.lat() - refLat) * metersPerLatDeg;
            writeSeg(out, count++, t0, t1, x0, y0, p1.altitudeM(),
                    (x1 - x0) / dt, (y1 - y0) / dt, (p2.altitudeM() - p1.altitudeM()) / dt,
                    p1.lat(), p1.lon(), (p2.lat() - p1.lat()) / dt, dLonStep / dt);
        }
        return count;
    }

    private static int buildVerticalOrStaticSegments(
            List<Waypoint3D> points, double startSec, double endSec, double duration,
            double refLat, double refLon, double metersPerLatDeg, double metersPerLonDeg, double[] out) {
        int n = points.size();
        double totalVert = 0.0;
        for (int i = 0; i < n - 1; i++) {
            totalVert += Math.abs(points.get(i + 1).altitudeM() - points.get(i).altitudeM());
        }
        if (totalVert <= 0.001) {
            Waypoint3D p = points.get(0);
            writeSeg(out, 0, startSec, endSec,
                    normalizeDeltaLon(p.lon() - refLon) * metersPerLonDeg,
                    (p.lat() - refLat) * metersPerLatDeg, p.altitudeM(),
                    0.0, 0.0, 0.0, p.lat(), p.lon(), 0.0, 0.0);
            return 1;
        }
        int count = 0;
        double accVert = 0.0;
        for (int i = 0; i < n - 1; i++) {
            Waypoint3D p1 = points.get(i);
            Waypoint3D p2 = points.get(i + 1);
            double segVert = Math.abs(p2.altitudeM() - p1.altitudeM());
            if (segVert <= 1e-6) {
                continue;
            }
            double t0 = startSec + duration * (accVert / totalVert);
            accVert += segVert;
            double t1 = startSec + duration * (accVert / totalVert);
            double dt = t1 - t0;
            if (dt <= 1e-9) {
                continue;
            }
            writeSeg(out, count++, t0, t1,
                    normalizeDeltaLon(p1.lon() - refLon) * metersPerLonDeg,
                    (p1.lat() - refLat) * metersPerLatDeg, p1.altitudeM(),
                    0.0, 0.0, (p2.altitudeM() - p1.altitudeM()) / dt,
                    p1.lat(), p1.lon(), 0.0, 0.0);
        }
        return count;
    }

    private static void writeSeg(
            double[] out, int index, double t0, double t1, double x0, double y0, double z0,
            double vx, double vy, double vz, double lat0, double lon0, double vLat, double vLon) {
        int o = index * STRIDE;
        out[o + T_START] = t0;
        out[o + T_END] = t1;
        out[o + X0] = x0;
        out[o + Y0] = y0;
        out[o + Z0] = z0;
        out[o + VX] = vx;
        out[o + VY] = vy;
        out[o + VZ] = vz;
        out[o + LAT0] = lat0;
        out[o + LON0] = lon0;
        out[o + VLAT] = vLat;
        out[o + VLON] = vLon;
    }

    static double secondsBetween(Instant start, Instant end) {
        return Duration.between(start, end).toNanos() / 1_000_000_000.0;
    }

    static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    }

    static double normalizeDeltaLon(double deltaLonDeg) {
        double d = deltaLonDeg;
        while (d > 180.0) {
            d -= 360.0;
        }
        while (d < -180.0) {
            d += 360.0;
        }
        return d;
    }
}
