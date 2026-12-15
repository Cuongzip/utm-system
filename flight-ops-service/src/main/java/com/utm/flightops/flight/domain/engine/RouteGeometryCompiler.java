package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CrossTrackResult;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.EnuSegment;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.RouteFingerprint;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.List;

public class RouteGeometryCompiler {

    public static final double METERS_PER_DEG_LAT = GeoMath.EARTH_RADIUS_M * Math.PI / 180.0;
    private static final double DEFAULT_ALTITUDE_M = 50.0;

    private record SegmentEval(double dist2d, double vertErr, double expectedAlt, double err3d, double t) {
    }

    public RouteFingerprint fingerprintRoute(List<List<Double>> coordinates, Double cruisingAltitude) {
        double defaultAlt = cruisingAltitude != null ? cruisingAltitude : DEFAULT_ALTITUDE_M;
        long h1 = 0x9E3779B97F4A7C15L;
        long h2 = 0xC2B2AE3D27D4EB4FL;
        if (coordinates != null) {
            for (List<Double> c : coordinates) {
                if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                    long lonBits = Double.doubleToLongBits(c.get(0));
                    long latBits = Double.doubleToLongBits(c.get(1));
                    long altBits = (c.size() >= 3 && c.get(2) != null)
                            ? Double.doubleToLongBits(c.get(2))
                            : Double.doubleToLongBits(defaultAlt);
                    h1 = (h1 * 31L) ^ lonBits ^ Long.rotateLeft(latBits, 21) ^ Long.rotateLeft(altBits, 43);
                    h2 = (h2 * 131L) ^ altBits ^ Long.rotateLeft(lonBits, 17) ^ Long.rotateLeft(latBits, 37);
                }
            }
        }
        int size = coordinates != null ? coordinates.size() : 0;
        return new RouteFingerprint(h1, h2, size, Double.doubleToLongBits(defaultAlt));
    }

    public CompiledRoute compileRoute(List<List<Double>> coordinates, Double cruisingAltitude) {
        if (coordinates == null || coordinates.isEmpty()) {
            return null;
        }
        double defaultAlt = cruisingAltitude != null ? cruisingAltitude : DEFAULT_ALTITUDE_M;
        RouteFingerprint fp = fingerprintRoute(coordinates, defaultAlt);

        List<double[]> validPts = new ArrayList<>(coordinates.size());
        for (List<Double> c : coordinates) {
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                double z = (c.size() >= 3 && c.get(2) != null) ? c.get(2) : defaultAlt;
                validPts.add(new double[] { c.get(0), c.get(1), z });
            }
        }
        if (validPts.isEmpty()) {
            return null;
        }

        double refLon = validPts.getFirst()[0];
        double refLat = validPts.getFirst()[1];
        double metersPerDegLon = METERS_PER_DEG_LAT * Math.max(1e-6, Math.cos(Math.toRadians(refLat)));

        int n = validPts.size();
        double[] ptX = new double[n];
        double[] ptY = new double[n];
        double[] ptZ = new double[n];
        for (int i = 0; i < n; i++) {
            double[] p = validPts.get(i);
            ptX[i] = (p[0] - refLon) * metersPerDegLon;
            ptY[i] = (p[1] - refLat) * METERS_PER_DEG_LAT;
            ptZ[i] = p[2];
        }

        int numSegs = Math.max(0, n - 1);
        double[] segLen2d = new double[numSegs];
        boolean[] isVert = new boolean[numSegs];
        for (int i = 0; i < numSegs; i++) {
            double dx = ptX[i + 1] - ptX[i];
            double dy = ptY[i + 1] - ptY[i];
            double len2d = Math.hypot(dx, dy);
            segLen2d[i] = len2d;
            isVert[i] = len2d <= 2.0;
        }

        EnuSegment[] segments = new EnuSegment[numSegs];
        for (int i = 0; i < numSegs; i++) {
            double x1 = ptX[i];
            double y1 = ptY[i];
            double z1 = ptZ[i];
            double x2 = ptX[i + 1];
            double y2 = ptY[i + 1];
            double z2 = ptZ[i + 1];
            double dx = x2 - x1;
            double dy = y2 - y1;
            double dz = z2 - z1;
            double len2d = segLen2d[i];
            double len2dSq = dx * dx + dy * dy;
            double invLen2dSq = len2dSq > 1e-9 ? (1.0 / len2dSq) : 0.0;

            boolean depVtolRamp = !isVert[i] && dz > 1.0 && i > 0 && isVert[i - 1] && ptZ[i - 1] <= 1.0;
            boolean arrVtolRamp = !isVert[i] && dz < -1.0 && (i + 1) < numSegs && isVert[i + 1] && ptZ[i + 2] <= 1.0;

            segments[i] = new EnuSegment(
                    x1, y1, z1, x2, y2, z2, dx, dy, dz,
                    len2d, invLen2dSq,
                    Math.min(x1, x2), Math.max(x1, x2), Math.min(y1, y2), Math.max(y1, y2),
                    isVert[i],
                    depVtolRamp || arrVtolRamp);
        }

        double[] suffixDist = new double[n];
        for (int i = n - 2; i >= 0; i--) {
            suffixDist[i] = suffixDist[i + 1] + segLen2d[i];
        }

        return new CompiledRoute(
                fp, refLat, refLon, metersPerDegLon, defaultAlt, ptX, ptY, ptZ, segments, suffixDist);
    }

    public CrossTrackResult evaluateCrossTrackError(
            CompiledRoute compiled,
            Integer segmentCursor,
            double pLat,
            double pLon,
            double pAlt,
            double corridorRadiusM,
            double altitudeBufferM) {
        if (compiled == null) {
            return new CrossTrackResult(0.0, 0.0, pAlt, -1, 0.0);
        }

        double px = (pLon - compiled.refLon()) * compiled.metersPerDegLon();
        double py = (pLat - compiled.refLat()) * METERS_PER_DEG_LAT;

        if (compiled.segments().length == 0) {
            double dx = px - compiled.ptX()[0];
            double dy = py - compiled.ptY()[0];
            double dist = Math.hypot(dx, dy);
            double wAlt = compiled.ptZ()[0];
            return new CrossTrackResult(dist, Math.abs(pAlt - wAlt), wAlt, 0, 0.0);
        }

        EnuSegment[] segments = compiled.segments();
        int numSegs = segments.length;

        double best3dError = Double.MAX_VALUE;
        double minDistance = Double.MAX_VALUE;
        double correspondingVerticalError = 0.0;
        double correspondingExpectedAlt = compiled.defaultAlt();
        int bestSegIdx = 0;
        double bestT = 0.0;

        int winStart = -1;
        int winEnd = -1;
        if (segmentCursor != null && segmentCursor >= 0 && segmentCursor < numSegs) {
            winStart = Math.max(0, segmentCursor - 1);
            winEnd = Math.min(numSegs - 1, segmentCursor + 3);
            for (int i = winStart; i <= winEnd; i++) {
                SegmentEval eval = evaluateEnuSegment(px, py, pAlt, segments[i], corridorRadiusM);
                if (isBetterEval(eval, best3dError, minDistance)) {
                    best3dError = eval.err3d();
                    minDistance = eval.dist2d();
                    correspondingVerticalError = eval.vertErr();
                    correspondingExpectedAlt = eval.expectedAlt();
                    bestSegIdx = i;
                    bestT = eval.t();
                }
            }
            if (minDistance <= corridorRadiusM && correspondingVerticalError <= altitudeBufferM) {
                double remainingM = (1.0 - bestT) * segments[bestSegIdx].len2d()
                        + compiled.suffixDist()[bestSegIdx + 1];
                return new CrossTrackResult(minDistance, correspondingVerticalError, correspondingExpectedAlt,
                        bestSegIdx, remainingM);
            }
        }

        for (int i = 0; i < numSegs; i++) {
            if (i >= winStart && i <= winEnd) {
                continue;
            }
            EnuSegment seg = segments[i];
            double dxBox = px < seg.minX() ? (seg.minX() - px) : (px > seg.maxX() ? (px - seg.maxX()) : 0.0);
            double dyBox = py < seg.minY() ? (seg.minY() - py) : (py > seg.maxY() ? (py - seg.maxY()) : 0.0);
            if (best3dError < Double.MAX_VALUE && (dxBox * dxBox + dyBox * dyBox) > (best3dError * best3dError)) {
                continue;
            }
            SegmentEval eval = evaluateEnuSegment(px, py, pAlt, seg, corridorRadiusM);
            if (isBetterEval(eval, best3dError, minDistance)) {
                best3dError = eval.err3d();
                minDistance = eval.dist2d();
                correspondingVerticalError = eval.vertErr();
                correspondingExpectedAlt = eval.expectedAlt();
                bestSegIdx = i;
                bestT = eval.t();
            }
        }

        double remainingM = (1.0 - bestT) * segments[bestSegIdx].len2d() + compiled.suffixDist()[bestSegIdx + 1];
        return new CrossTrackResult(minDistance, correspondingVerticalError, correspondingExpectedAlt,
                bestSegIdx, remainingM);
    }

    public Double estimateRemainingSeconds(CrossTrackResult result, Double groundSpeedMs) {
        if (result == null || groundSpeedMs == null || groundSpeedMs <= 0.5) {
            return null;
        }
        return result.remainingDistanceM() / groundSpeedMs;
    }

    private static boolean isBetterEval(SegmentEval eval, double best3dError, double minDistance) {
        return eval.err3d() + 1e-6 < best3dError
                || (Math.abs(eval.err3d() - best3dError) <= 1e-6 && eval.dist2d() < minDistance);
    }

    private static SegmentEval evaluateEnuSegment(
            double px,
            double py,
            double pAlt,
            EnuSegment seg,
            double corridorRadiusM) {
        double dist2d;
        double vertErr;
        double expectedAlt;
        double t;

        if (seg.verticalShaft()) {
            double d1 = Math.hypot(px - seg.x1(), py - seg.y1());
            double d2 = Math.hypot(px - seg.x2(), py - seg.y2());
            dist2d = Math.min(d1, d2);
            t = d2 < d1 ? 1.0 : 0.0;
            double minSegAlt = Math.min(seg.z1(), seg.z2());
            double maxSegAlt = Math.max(seg.z1(), seg.z2());
            vertErr = pAlt < minSegAlt ? (minSegAlt - pAlt) : (pAlt > maxSegAlt ? (pAlt - maxSegAlt) : 0.0);
            expectedAlt = Math.max(minSegAlt, Math.min(maxSegAlt, pAlt));
        } else {
            double rawT = ((px - seg.x1()) * seg.dx() + (py - seg.y1()) * seg.dy()) * seg.invLen2dSq();
            t = Math.max(0.0, Math.min(1.0, rawT));
            double projX = seg.x1() + t * seg.dx();
            double projY = seg.y1() + t * seg.dy();
            dist2d = Math.hypot(px - projX, py - projY);

            double nominalAlt = seg.z1() + t * seg.dz();
            double slopeMargin = Math.abs(seg.dz()) > 1e-3
                    ? Math.min(corridorRadiusM, 15.0) * (Math.abs(seg.dz()) / seg.len2d())
                    : 0.0;

            if (seg.terminalVtolRamp()) {
                double maxSegAlt = Math.max(seg.z1(), seg.z2());
                boolean inRampFootprint = (rawT >= 0.0 && rawT <= 1.0)
                        || (seg.dz() > 0.0 && rawT < 0.0 && dist2d <= 15.0)
                        || (seg.dz() < 0.0 && rawT > 1.0 && dist2d <= 15.0);
                if (inRampFootprint && pAlt >= nominalAlt - slopeMargin && pAlt <= maxSegAlt) {
                    vertErr = 0.0;
                    expectedAlt = pAlt;
                } else if (pAlt < nominalAlt - slopeMargin) {
                    vertErr = (nominalAlt - slopeMargin) - pAlt;
                    expectedAlt = nominalAlt;
                } else {
                    vertErr = Math.max(0.0, pAlt - maxSegAlt);
                    expectedAlt = maxSegAlt;
                }
            } else {
                expectedAlt = nominalAlt;
                vertErr = Math.max(0.0, Math.abs(pAlt - nominalAlt) - slopeMargin);
            }
        }

        return new SegmentEval(dist2d, vertErr, expectedAlt, Math.hypot(dist2d, vertErr), t);
    }
}
