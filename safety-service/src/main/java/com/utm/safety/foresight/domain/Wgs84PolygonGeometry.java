package com.utm.safety.foresight.domain;

import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Wgs84PolygonGeometry {

    static final double EPS = 1e-12;
    private static final double METERS_PER_DEG_LAT = GeoMath.EARTH_RADIUS_M * Math.PI / 180.0;

    private Wgs84PolygonGeometry() {
    }

    public record FlattenedRing(
            double[] lons,
            double[] lats,
            double minLat,
            double maxLat,
            double minLon,
            double maxLon) {
    }

    public record FlattenedPolygon(
            FlattenedRing exterior,
            FlattenedRing[] holes,
            double[] bbox) {
    }

    public record ParametricInterval(double start, double end) {
    }

    public static boolean hasRawPolygonCoordinates(List<List<List<Double>>> coordinates) {
        return coordinates != null
                && !coordinates.isEmpty()
                && coordinates.getFirst() != null
                && coordinates.getFirst().size() >= 3;
    }

    public static FlattenedPolygon flattenPolygon(List<List<List<Double>>> coordinates) {
        if (coordinates == null || coordinates.isEmpty()) {
            return null;
        }
        FlattenedRing exterior = flattenRing(coordinates.getFirst());
        if (exterior == null) {
            return null;
        }
        int ringCount = coordinates.size();
        FlattenedRing[] holes;
        if (ringCount <= 1) {
            holes = new FlattenedRing[0];
        } else {
            List<FlattenedRing> holeList = new ArrayList<>(ringCount - 1);
            for (int i = 1; i < ringCount; i++) {
                FlattenedRing hole = flattenRing(coordinates.get(i));
                if (hole != null) {
                    holeList.add(hole);
                }
            }
            holes = holeList.toArray(FlattenedRing[]::new);
        }
        double[] bbox = new double[]{exterior.minLat(), exterior.maxLat(), exterior.minLon(), exterior.maxLon()};
        return new FlattenedPolygon(exterior, holes, bbox);
    }

    private static FlattenedRing flattenRing(List<List<Double>> ring) {
        if (ring == null || ring.size() < 3) {
            return null;
        }
        double[] tmpLons = new double[ring.size()];
        double[] tmpLats = new double[ring.size()];
        int n = 0;
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        for (List<Double> coord : ring) {
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double lon = coord.get(0);
            double lat = coord.get(1);
            if (!Double.isFinite(lon) || !Double.isFinite(lat)) {
                continue;
            }
            if (n > 0 && Math.abs(lon - tmpLons[n - 1]) <= EPS && Math.abs(lat - tmpLats[n - 1]) <= EPS) {
                continue;
            }
            tmpLons[n] = lon;
            tmpLats[n] = lat;
            if (lat < minLat) minLat = lat;
            if (lat > maxLat) maxLat = lat;
            if (lon < minLon) minLon = lon;
            if (lon > maxLon) maxLon = lon;
            n++;
        }
        if (n > 1 && Math.abs(tmpLons[n - 1] - tmpLons[0]) <= EPS && Math.abs(tmpLats[n - 1] - tmpLats[0]) <= EPS) {
            n--;
        }
        if (n < 3) {
            return null;
        }
        double[] lons = (n == tmpLons.length) ? tmpLons : Arrays.copyOf(tmpLons, n);
        double[] lats = (n == tmpLats.length) ? tmpLats : Arrays.copyOf(tmpLats, n);
        return new FlattenedRing(lons, lats, minLat, maxLat, minLon, maxLon);
    }

    public static boolean doBoundingBoxesIntersect(
            double aMinLat, double aMaxLat, double aMinLon, double aMaxLon, double[] b) {
        return b == null || (aMinLat <= b[1] && aMaxLat >= b[0] && aMinLon <= b[3] && aMaxLon >= b[2]);
    }

    public static boolean isPointInRing(double lat, double lon, FlattenedRing ring) {
        if (ring == null || lat < ring.minLat() || lat > ring.maxLat()
                || lon < ring.minLon() || lon > ring.maxLon()) {
            return false;
        }
        double[] xs = ring.lons();
        double[] ys = ring.lats();
        int n = xs.length;
        boolean inside = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = xs[i];
            double yi = ys[i];
            double xj = xs[j];
            double yj = ys[j];
            if (((yi > lat) != (yj > lat)) && (lon < (xj - xi) * (lat - yi) / (yj - yi) + xi)) {
                inside = !inside;
            }
        }
        return inside;
    }

    public static boolean isPointInPolygon(double lat, double lon, FlattenedPolygon polygon) {
        if (polygon == null || !isPointInRing(lat, lon, polygon.exterior())) {
            return false;
        }
        for (FlattenedRing hole : polygon.holes()) {
            if (isPointInRing(lat, lon, hole)) {
                return false;
            }
        }
        return true;
    }

    public static ParametricInterval solveLinearAltitudeInterval(
            double alt1, double alt2, double lowerBound, double upperBound,
            boolean strictLower, boolean strictUpper) {
        if (lowerBound > upperBound) {
            return null;
        }
        double dAlt = alt2 - alt1;
        if (Math.abs(dAlt) <= EPS) {
            boolean okLow = !Double.isFinite(lowerBound) || (strictLower ? alt1 > lowerBound : alt1 >= lowerBound);
            boolean okHigh = !Double.isFinite(upperBound) || (strictUpper ? alt1 < upperBound : alt1 <= upperBound);
            return (okLow && okHigh) ? new ParametricInterval(0.0, 1.0) : null;
        }
        double tStart = 0.0;
        double tEnd = 1.0;
        if (dAlt > 0.0) {
            if (Double.isFinite(lowerBound)) tStart = Math.max(tStart, (lowerBound - alt1) / dAlt);
            if (Double.isFinite(upperBound)) tEnd = Math.min(tEnd, (upperBound - alt1) / dAlt);
        } else {
            if (Double.isFinite(upperBound)) tStart = Math.max(tStart, (upperBound - alt1) / dAlt);
            if (Double.isFinite(lowerBound)) tEnd = Math.min(tEnd, (lowerBound - alt1) / dAlt);
        }
        if (tStart > tEnd) {
            return null;
        }
        if ((strictLower || strictUpper) && tEnd - tStart <= EPS) {
            double midAlt = alt1 + 0.5 * (tStart + tEnd) * dAlt;
            boolean okLow = !Double.isFinite(lowerBound) || (strictLower ? midAlt > lowerBound : midAlt >= lowerBound);
            boolean okHigh = !Double.isFinite(upperBound) || (strictUpper ? midAlt < upperBound : midAlt <= upperBound);
            if (!okLow || !okHigh) {
                return null;
            }
        }
        return new ParametricInterval(tStart, tEnd);
    }

    public static List<ParametricInterval> clipSegmentToPolygon(
            double lat1, double lon1, double lat2, double lon2,
            double tMin, double tMax, FlattenedPolygon polygon) {
        if (polygon == null || tMin > tMax) {
            return List.of();
        }
        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        double latA = lat1 + tMin * dLat;
        double lonA = lon1 + tMin * dLon;
        double latB = lat1 + tMax * dLat;
        double lonB = lon1 + tMax * dLon;
        double[] bbox = polygon.bbox();
        double segMinLat = Math.min(latA, latB);
        double segMaxLat = Math.max(latA, latB);
        double segMinLon = Math.min(lonA, lonB);
        double segMaxLon = Math.max(lonA, lonB);
        if (segMaxLat < bbox[0] - EPS || segMinLat > bbox[1] + EPS
                || segMaxLon < bbox[2] - EPS || segMinLon > bbox[3] + EPS) {
            return List.of();
        }
        if (tMax - tMin <= 1e-11 || (Math.abs(dLat) <= 1e-14 && Math.abs(dLon) <= 1e-14)) {
            double midT = 0.5 * (tMin + tMax);
            return isPointInPolygon(lat1 + midT * dLat, lon1 + midT * dLon, polygon)
                    ? List.of(new ParametricInterval(tMin, tMax)) : List.of();
        }
        double[] ts = new double[16];
        int[] countBox = new int[]{2};
        ts[0] = tMin;
        ts[1] = tMax;
        ts = collectRingCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                segMinLat, segMaxLat, segMinLon, segMaxLon, polygon.exterior(), ts, countBox);
        for (FlattenedRing hole : polygon.holes()) {
            ts = collectRingCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                    segMinLat, segMaxLat, segMinLon, segMaxLon, hole, ts, countBox);
        }
        int count = countBox[0];
        Arrays.sort(ts, 0, count);
        List<ParametricInterval> result = new ArrayList<>(2);
        double prevT = ts[0];
        for (int k = 1; k < count; k++) {
            double nextT = ts[k];
            if (nextT - prevT <= 1e-11) {
                continue;
            }
            double midT = 0.5 * (prevT + nextT);
            if (isPointInPolygon(lat1 + midT * dLat, lon1 + midT * dLon, polygon)) {
                if (!result.isEmpty() && Math.abs(result.getLast().end() - prevT) <= 1e-9) {
                    ParametricInterval last = result.removeLast();
                    result.add(new ParametricInterval(last.start(), nextT));
                } else {
                    result.add(new ParametricInterval(prevT, nextT));
                }
            }
            prevT = nextT;
        }
        return result;
    }

    private static double[] collectRingCrossings(
            double lat1, double lon1, double dLat, double dLon, double tMin, double tMax,
            double segMinLat, double segMaxLat, double segMinLon, double segMaxLon,
            FlattenedRing ring, double[] ts, int[] countBox) {
        if (ring == null || segMaxLat < ring.minLat() - EPS || segMinLat > ring.maxLat() + EPS
                || segMaxLon < ring.minLon() - EPS || segMinLon > ring.maxLon() + EPS) {
            return ts;
        }
        double[] xs = ring.lons();
        double[] ys = ring.lats();
        int n = xs.length;
        double segLenSq = dLon * dLon + dLat * dLat;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            double cx = xs[i];
            double cy = ys[i];
            double ex = xs[next] - cx;
            double ey = ys[next] - cy;
            double rxs = dLon * ey - dLat * ex;
            double qpx = cx - lon1;
            double qpy = cy - lat1;
            if (Math.abs(rxs) > 1e-15) {
                double t = (qpx * ey - qpy * ex) / rxs;
                if (t < tMin - 1e-11 || t > tMax + 1e-11) continue;
                double u = (qpx * dLat - qpy * dLon) / rxs;
                if (u < -1e-11 || u > 1.0 + 1e-11) continue;
                ts = appendT(ts, countBox, Math.max(tMin, Math.min(tMax, t)));
            } else if (segLenSq > 1e-24 && Math.abs(qpx * dLat - qpy * dLon) <= 1e-12 * Math.sqrt(segLenSq)) {
                double tC = ((cx - lon1) * dLon + (cy - lat1) * dLat) / segLenSq;
                double tD = ((xs[next] - lon1) * dLon + (ys[next] - lat1) * dLat) / segLenSq;
                double lo = Math.max(tMin, Math.min(tC, tD));
                double hi = Math.min(tMax, Math.max(tC, tD));
                if (lo <= hi) {
                    ts = appendT(ts, countBox, lo);
                    ts = appendT(ts, countBox, hi);
                }
            }
        }
        return ts;
    }

    private static double[] appendT(double[] ts, int[] countBox, double val) {
        int c = countBox[0];
        if (c == ts.length) {
            ts = Arrays.copyOf(ts, ts.length * 2);
        }
        ts[c] = val;
        countBox[0] = c + 1;
        return ts;
    }

    public static List<ParametricInterval> subtractIntervals(
            List<ParametricInterval> base, List<ParametricInterval> remove) {
        if (base == null || base.isEmpty() || remove == null || remove.isEmpty()) {
            return base == null ? List.of() : base;
        }
        List<ParametricInterval> current = base;
        for (ParametricInterval rem : remove) {
            if (current.isEmpty()) return List.of();
            List<ParametricInterval> next = new ArrayList<>(current.size() + 1);
            for (ParametricInterval iv : current) {
                if (rem.end() <= iv.start() + 1e-11 || rem.start() >= iv.end() - 1e-11) {
                    next.add(iv);
                } else {
                    if (rem.start() > iv.start() + 1e-11) next.add(new ParametricInterval(iv.start(), rem.start()));
                    if (rem.end() < iv.end() - 1e-11) next.add(new ParametricInterval(rem.end(), iv.end()));
                }
            }
            current = next;
        }
        return current;
    }

    public static ParametricInterval solveCircleIntersectionInterval(
            double lat1, double lon1, double lat2, double lon2,
            double centerLat, double centerLon, double radiusM) {
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(centerLat)));
        double metersPerDegLon = METERS_PER_DEG_LAT * cosLat;
        double x1 = (lon1 - centerLon) * metersPerDegLon;
        double y1 = (lat1 - centerLat) * METERS_PER_DEG_LAT;
        double dx = (lon2 - lon1) * metersPerDegLon;
        double dy = (lat2 - lat1) * METERS_PER_DEG_LAT;
        double a = dx * dx + dy * dy;
        double c = x1 * x1 + y1 * y1 - radiusM * radiusM;
        if (a <= 1e-9) {
            return c <= 0.0 ? new ParametricInterval(0.0, 1.0) : null;
        }
        double b = 2.0 * (x1 * dx + y1 * dy);
        double disc = b * b - 4.0 * a * c;
        if (disc < 0.0) {
            return null;
        }
        double sqrtD = Math.sqrt(disc);
        double t1 = Math.max(0.0, (-b - sqrtD) / (2.0 * a));
        double t2 = Math.min(1.0, (-b + sqrtD) / (2.0 * a));
        return t1 <= t2 ? new ParametricInterval(t1, t2) : null;
    }
}
