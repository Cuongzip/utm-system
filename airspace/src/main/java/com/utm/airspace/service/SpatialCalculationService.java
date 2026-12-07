package com.utm.airspace.service;

import com.utm.airspace.viewmodel.check.AirspaceCheckPointVm;
import com.utm.airspace.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.commonlibrary.exception.BadRequestException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Service
public class SpatialCalculationService {

    public static final int MAX_SAMPLED_POINTS = 2_000;
    private static final double EARTH_RADIUS_METERS = 6371000.0;
    private static final double METERS_PER_DEG_LAT = EARTH_RADIUS_METERS * Math.PI / 180.0;
    private static final double EPS = 1e-12;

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

    public record Interval(double start, double end) {
    }

    public void validatePolygon(GeoJsonPolygonVm geometry) {
        if (geometry == null) {
            throw new BadRequestException("Geometry cannot be null");
        }
        if (!"Polygon".equalsIgnoreCase(geometry.type())) {
            throw new BadRequestException("Geometry type must be 'Polygon'");
        }
        if (geometry.coordinates() == null || geometry.coordinates().isEmpty()) {
            throw new BadRequestException("Polygon coordinates cannot be empty");
        }

        List<List<Double>> exteriorRing = geometry.coordinates().getFirst();
        if (exteriorRing == null || exteriorRing.size() < 4) {
            throw new BadRequestException("Polygon exterior ring must contain at least 4 coordinate pairs (closed ring)");
        }

        for (List<List<Double>> ring : geometry.coordinates()) {
            if (ring == null || ring.size() < 4) {
                throw new BadRequestException("Polygon ring must contain at least 4 coordinate pairs (closed ring)");
            }
            for (List<Double> coord : ring) {
                if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                    throw new BadRequestException("Coordinates must contain at least [longitude, latitude]");
                }
                double lon = coord.get(0);
                double lat = coord.get(1);
                if (!Double.isFinite(lon) || !Double.isFinite(lat)
                        || lon < -180.0 || lon > 180.0 || lat < -90.0 || lat > 90.0) {
                    throw new BadRequestException("Polygon coordinates must be valid WGS84 [longitude, latitude] values");
                }
            }
            List<Double> ringFirst = ring.getFirst();
            List<Double> ringLast = ring.getLast();
            double diffLon = Math.abs(ringFirst.get(0) - ringLast.get(0));
            double diffLat = Math.abs(ringFirst.get(1) - ringLast.get(1));
            if (diffLon > 1e-6 || diffLat > 1e-6) {
                throw new BadRequestException("Polygon ring must be closed (first coordinate must match last coordinate)");
            }
        }
    }

    public double[] computeBoundingBox(GeoJsonPolygonVm geometry) {
        if (geometry == null || geometry.coordinates() == null || geometry.coordinates().isEmpty()) {
            return null;
        }
        List<List<Double>> exteriorRing = geometry.coordinates().getFirst();
        if (exteriorRing == null || exteriorRing.isEmpty()) {
            return null;
        }
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        boolean found = false;
        for (List<Double> coord : exteriorRing) {
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double lon = coord.get(0);
            double lat = coord.get(1);
            if (lat < minLat) minLat = lat;
            if (lat > maxLat) maxLat = lat;
            if (lon < minLon) minLon = lon;
            if (lon > maxLon) maxLon = lon;
            found = true;
        }
        return found ? new double[]{minLat, maxLat, minLon, maxLon} : null;
    }

    public static double[] computePolylineBoundingBox(List<AirspaceCheckPointVm> points) {
        if (points == null || points.isEmpty()) {
            return null;
        }
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        boolean found = false;
        for (AirspaceCheckPointVm pt : points) {
            if (pt == null || pt.lat() == null || pt.lon() == null) {
                continue;
            }
            double lat = pt.lat();
            double lon = pt.lon();
            if (lat < minLat) minLat = lat;
            if (lat > maxLat) maxLat = lat;
            if (lon < minLon) minLon = lon;
            if (lon > maxLon) maxLon = lon;
            found = true;
        }
        return found ? new double[]{minLat, maxLat, minLon, maxLon} : null;
    }

    public static boolean isPointInBoundingBox(double lat, double lon, double[] bbox) {
        return bbox == null || (lat >= bbox[0] && lat <= bbox[1] && lon >= bbox[2] && lon <= bbox[3]);
    }

    public static boolean doBoundingBoxesIntersect(double[] a, double[] b) {
        return a == null || b == null || (a[0] <= b[1] && a[1] >= b[0] && a[2] <= b[3] && a[3] >= b[2]);
    }

    public boolean isPointInPolygon(double lat, double lon, GeoJsonPolygonVm geometry) {
        return isPointInPolygon(lat, lon, geometry, computeBoundingBox(geometry));
    }

    public boolean isPointInPolygon(double lat, double lon, GeoJsonPolygonVm geometry, double[] bbox) {
        if (geometry == null || geometry.coordinates() == null || geometry.coordinates().isEmpty()) {
            return false;
        }
        if (bbox != null && !isPointInBoundingBox(lat, lon, bbox)) {
            return false;
        }

        List<List<Double>> exteriorRing = geometry.coordinates().getFirst();
        if (!isPointInPolygonRing(lat, lon, exteriorRing)) {
            return false;
        }

        for (int i = 1; i < geometry.coordinates().size(); i++) {
            List<List<Double>> holeRing = geometry.coordinates().get(i);
            if (isPointInPolygonRing(lat, lon, holeRing)) {
                return false;
            }
        }

        return true;
    }

    public boolean isPointInPolygonRing(double lat, double lon, List<List<Double>> ring) {
        if (ring == null || ring.size() < 3) {
            return false;
        }

        boolean inside = false;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
            List<Double> vi = ring.get(i);
            List<Double> vj = ring.get(j);

            if (vi.size() < 2 || vj.size() < 2) {
                continue;
            }

            double xi = vi.get(0); // lon
            double yi = vi.get(1); // lat
            double xj = vj.get(0); // lon
            double yj = vj.get(1); // lat

            boolean intersect = ((yi > lat) != (yj > lat))
                    && (lon < (xj - xi) * (lat - yi) / (yj - yi) + xi);
            if (intersect) {
                inside = !inside;
            }
        }

        return inside;
    }

    public double calculateDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

        return EARTH_RADIUS_METERS * c;
    }

    public List<SampledPoint> samplePolyline(List<AirspaceCheckPointVm> points, double spacingM) {
        List<SampledPoint> sampledPoints = new ArrayList<>();
        if (points == null || points.isEmpty()) {
            return sampledPoints;
        }

        int segmentCount = points.size() - 1;
        double[] segDists = new double[segmentCount];
        double totalDist = 0.0;
        for (int i = 0; i < segmentCount; i++) {
            AirspaceCheckPointVm p1 = points.get(i);
            AirspaceCheckPointVm p2 = points.get(i + 1);
            segDists[i] = calculateDistanceMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon());
            totalDist += segDists[i];
        }

        double safeSpacingM = Math.max(1.0, spacingM);
        int[] stepsPerSegment = new int[segmentCount];
        long totalPoints = 1;
        for (int i = 0; i < segmentCount; i++) {
            int s = Math.max(1, (int) Math.ceil(segDists[i] / safeSpacingM));
            stepsPerSegment[i] = s;
            totalPoints += s;
        }
        if (totalPoints > MAX_SAMPLED_POINTS) {
            if (points.size() >= MAX_SAMPLED_POINTS) {
                java.util.Arrays.fill(stepsPerSegment, 1);
            } else {
                int extraBudget = MAX_SAMPLED_POINTS - points.size();
                double effectiveSpacing = Math.max(safeSpacingM, totalDist / extraBudget);
                long cappedTotal = 1;
                for (int i = 0; i < segmentCount; i++) {
                    int s = Math.max(1, (int) Math.ceil(segDists[i] / effectiveSpacing));
                    stepsPerSegment[i] = s;
                    cappedTotal += s;
                }
                while (cappedTotal > MAX_SAMPLED_POINTS) {
                    int maxIdx = -1;
                    for (int i = 0; i < segmentCount; i++) {
                        if (stepsPerSegment[i] > 1 && (maxIdx < 0 || stepsPerSegment[i] > stepsPerSegment[maxIdx])) {
                            maxIdx = i;
                        }
                    }
                    if (maxIdx < 0) {
                        break;
                    }
                    stepsPerSegment[maxIdx]--;
                    cappedTotal--;
                }
            }
        }

        double cumulativeDistance = 0.0;
        for (int i = 0; i < segmentCount; i++) {
            AirspaceCheckPointVm p1 = points.get(i);
            AirspaceCheckPointVm p2 = points.get(i + 1);
            double segDist = segDists[i];
            int steps = stepsPerSegment[i];

            for (int step = 0; step < steps; step++) {
                double fraction = (double) step / steps;
                double lat = p1.lat() + fraction * (p2.lat() - p1.lat());
                double lon = p1.lon() + fraction * (p2.lon() - p1.lon());
                double alt = p1.alt() + fraction * (p2.alt() - p1.alt());
                double currentDist = cumulativeDistance + fraction * segDist;

                sampledPoints.add(new SampledPoint(lat, lon, alt, i, currentDist));
            }

            cumulativeDistance += segDist;
        }

        AirspaceCheckPointVm lastPoint = points.getLast();
        sampledPoints.add(new SampledPoint(lastPoint.lat(), lastPoint.lon(), lastPoint.alt(), points.size() - 1, cumulativeDistance));

        return sampledPoints;
    }

    public FlattenedPolygon flattenPolygon(GeoJsonPolygonVm geometry) {
        if (geometry == null || geometry.coordinates() == null || geometry.coordinates().isEmpty()) {
            return null;
        }
        FlattenedRing exterior = flattenRing(geometry.coordinates().getFirst());
        if (exterior == null) {
            return null;
        }
        int ringCount = geometry.coordinates().size();
        FlattenedRing[] holes;
        if (ringCount <= 1) {
            holes = new FlattenedRing[0];
        } else {
            List<FlattenedRing> holeList = new ArrayList<>(ringCount - 1);
            for (int i = 1; i < ringCount; i++) {
                FlattenedRing hole = flattenRing(geometry.coordinates().get(i));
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
            boolean intersect = ((yi > lat) != (yj > lat))
                    && (lon < (xj - xi) * (lat - yi) / (yj - yi) + xi);
            if (intersect) {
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

    public static Interval solveLinearAltitudeInterval(
            double alt1,
            double alt2,
            double lowerBound,
            double upperBound,
            boolean strictLower,
            boolean strictUpper) {
        if (lowerBound > upperBound) {
            return null;
        }
        double dAlt = alt2 - alt1;
        if (Math.abs(dAlt) <= EPS) {
            boolean okLow = !Double.isFinite(lowerBound)
                    || (strictLower ? alt1 > lowerBound : alt1 >= lowerBound);
            boolean okHigh = !Double.isFinite(upperBound)
                    || (strictUpper ? alt1 < upperBound : alt1 <= upperBound);
            return (okLow && okHigh) ? new Interval(0.0, 1.0) : null;
        }

        double tStart = 0.0;
        double tEnd = 1.0;
        if (dAlt > 0.0) {
            if (Double.isFinite(lowerBound)) {
                tStart = Math.max(tStart, (lowerBound - alt1) / dAlt);
            }
            if (Double.isFinite(upperBound)) {
                tEnd = Math.min(tEnd, (upperBound - alt1) / dAlt);
            }
        } else {
            if (Double.isFinite(upperBound)) {
                tStart = Math.max(tStart, (upperBound - alt1) / dAlt);
            }
            if (Double.isFinite(lowerBound)) {
                tEnd = Math.min(tEnd, (lowerBound - alt1) / dAlt);
            }
        }
        if (tStart > tEnd) {
            return null;
        }
        if ((strictLower || strictUpper) && tEnd - tStart <= EPS) {
            double midAlt = alt1 + 0.5 * (tStart + tEnd) * dAlt;
            boolean okLow = !Double.isFinite(lowerBound)
                    || (strictLower ? midAlt > lowerBound : midAlt >= lowerBound);
            boolean okHigh = !Double.isFinite(upperBound)
                    || (strictUpper ? midAlt < upperBound : midAlt <= upperBound);
            if (!okLow || !okHigh) {
                return null;
            }
        }
        return new Interval(tStart, tEnd);
    }

    public static List<Interval> clipSegmentToPolygon(
            double lat1,
            double lon1,
            double lat2,
            double lon2,
            double tMin,
            double tMax,
            FlattenedPolygon polygon) {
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
                    ? List.of(new Interval(tMin, tMax))
                    : List.of();
        }

        double[] ts = new double[16];
        int count = 0;
        ts[count++] = tMin;
        ts[count++] = tMax;

        int[] countBox = new int[]{count};
        ts = collectRingCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                segMinLat, segMaxLat, segMinLon, segMaxLon, polygon.exterior(), ts, countBox);
        for (FlattenedRing hole : polygon.holes()) {
            ts = collectRingCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                    segMinLat, segMaxLat, segMinLon, segMaxLon, hole, ts, countBox);
        }
        count = countBox[0];
        Arrays.sort(ts, 0, count);

        List<Interval> result = new ArrayList<>(2);
        double prevT = ts[0];
        for (int k = 1; k < count; k++) {
            double nextT = ts[k];
            if (nextT - prevT <= 1e-11) {
                continue;
            }
            double midT = 0.5 * (prevT + nextT);
            double midLat = lat1 + midT * dLat;
            double midLon = lon1 + midT * dLon;
            if (isPointInPolygon(midLat, midLon, polygon)) {
                if (!result.isEmpty() && Math.abs(result.getLast().end() - prevT) <= 1e-9) {
                    Interval last = result.removeLast();
                    result.add(new Interval(last.start(), nextT));
                } else {
                    result.add(new Interval(prevT, nextT));
                }
            }
            prevT = nextT;
        }
        return result;
    }

    private static double[] collectRingCrossings(
            double lat1,
            double lon1,
            double dLat,
            double dLon,
            double tMin,
            double tMax,
            double segMinLat,
            double segMaxLat,
            double segMinLon,
            double segMaxLon,
            FlattenedRing ring,
            double[] ts,
            int[] countBox) {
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
            double dx = xs[next];
            double dy = ys[next];

            double ex = dx - cx;
            double ey = dy - cy;
            double rxs = dLon * ey - dLat * ex;
            double qpx = cx - lon1;
            double qpy = cy - lat1;

            if (Math.abs(rxs) > 1e-15) {
                double t = (qpx * ey - qpy * ex) / rxs;
                if (t < tMin - 1e-11 || t > tMax + 1e-11) {
                    continue;
                }
                double u = (qpx * dLat - qpy * dLon) / rxs;
                if (u < -1e-11 || u > 1.0 + 1e-11) {
                    continue;
                }
                double clampedT = Math.max(tMin, Math.min(tMax, t));
                ts = appendT(ts, countBox, clampedT);
            } else if (segLenSq > 1e-24) {
                double cross = Math.abs(qpx * dLat - qpy * dLon);
                if (cross <= 1e-12 * Math.sqrt(segLenSq)) {
                    double tC = ((cx - lon1) * dLon + (cy - lat1) * dLat) / segLenSq;
                    double tD = ((dx - lon1) * dLon + (dy - lat1) * dLat) / segLenSq;
                    double lo = Math.max(tMin, Math.min(tC, tD));
                    double hi = Math.min(tMax, Math.max(tC, tD));
                    if (lo <= hi) {
                        ts = appendT(ts, countBox, lo);
                        ts = appendT(ts, countBox, hi);
                    }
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

    public static List<Interval> subtractIntervals(List<Interval> base, List<Interval> remove) {
        if (base == null || base.isEmpty() || remove == null || remove.isEmpty()) {
            return base == null ? List.of() : base;
        }
        List<Interval> current = base;
        for (Interval rem : remove) {
            if (current.isEmpty()) {
                return List.of();
            }
            List<Interval> next = new ArrayList<>(current.size() + 1);
            for (Interval iv : current) {
                if (rem.end() <= iv.start() + 1e-11 || rem.start() >= iv.end() - 1e-11) {
                    next.add(iv);
                } else {
                    if (rem.start() > iv.start() + 1e-11) {
                        next.add(new Interval(iv.start(), rem.start()));
                    }
                    if (rem.end() < iv.end() - 1e-11) {
                        next.add(new Interval(rem.end(), iv.end()));
                    }
                }
            }
            current = next;
        }
        return current;
    }

    public static Interval solveCircleIntersectionInterval(
            double lat1,
            double lon1,
            double lat2,
            double lon2,
            double centerLat,
            double centerLon,
            double radiusM) {
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(centerLat)));
        double metersPerDegLon = METERS_PER_DEG_LAT * cosLat;
        double x1 = (lon1 - centerLon) * metersPerDegLon;
        double y1 = (lat1 - centerLat) * METERS_PER_DEG_LAT;
        double dx = (lon2 - lon1) * metersPerDegLon;
        double dy = (lat2 - lat1) * METERS_PER_DEG_LAT;
        double rSq = radiusM * radiusM;

        double a = dx * dx + dy * dy;
        double c = x1 * x1 + y1 * y1 - rSq;
        if (a <= 1e-9) {
            return c <= 0.0 ? new Interval(0.0, 1.0) : null;
        }
        double b = 2.0 * (x1 * dx + y1 * dy);
        double disc = b * b - 4.0 * a * c;
        if (disc < 0.0) {
            return null;
        }
        double sqrtD = Math.sqrt(disc);
        double t1 = Math.max(0.0, (-b - sqrtD) / (2.0 * a));
        double t2 = Math.min(1.0, (-b + sqrtD) / (2.0 * a));
        return t1 <= t2 ? new Interval(t1, t2) : null;
    }

    public boolean doesSegmentIntersectPolygon(double lat1, double lon1, double lat2, double lon2,
            GeoJsonPolygonVm geometry) {
        return doesSegmentIntersectPolygon(lat1, lon1, lat2, lon2, geometry, computeBoundingBox(geometry));
    }

    public boolean doesSegmentIntersectPolygon(double lat1, double lon1, double lat2, double lon2,
            GeoJsonPolygonVm geometry, double[] bbox) {
        if (geometry == null || geometry.coordinates() == null || geometry.coordinates().isEmpty()) {
            return false;
        }
        if (bbox != null) {
            double segMinLat = Math.min(lat1, lat2);
            double segMaxLat = Math.max(lat1, lat2);
            double segMinLon = Math.min(lon1, lon2);
            double segMaxLon = Math.max(lon1, lon2);
            if (segMaxLat < bbox[0] || segMinLat > bbox[1] || segMaxLon < bbox[2] || segMinLon > bbox[3]) {
                return false;
            }
        }
        FlattenedPolygon flat = flattenPolygon(geometry);
        if (flat == null) {
            return false;
        }
        if (!clipSegmentToPolygon(lat1, lon1, lat2, lon2, 0.0, 1.0, flat).isEmpty()) {
            return true;
        }
        if (isPointInPolygon(lat1, lon1, flat) || isPointInPolygon(lat2, lon2, flat)) {
            return true;
        }
        FlattenedRing exterior = flat.exterior();
        double[] xs = exterior.lons();
        double[] ys = exterior.lats();
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            if (doSegmentsIntersect(lon1, lat1, lon2, lat2, xs[i], ys[i], xs[next], ys[next])) {
                return true;
            }
        }
        return false;
    }

    private static boolean doSegmentsIntersect(double ax, double ay, double bx, double by,
            double cx, double cy, double dx, double dy) {
        int o1 = orientation(ax, ay, bx, by, cx, cy);
        int o2 = orientation(ax, ay, bx, by, dx, dy);
        int o3 = orientation(cx, cy, dx, dy, ax, ay);
        int o4 = orientation(cx, cy, dx, dy, bx, by);

        if (o1 != o2 && o3 != o4) {
            return true;
        }
        if (o1 == 0 && onSegment(ax, ay, cx, cy, bx, by)) {
            return true;
        }
        if (o2 == 0 && onSegment(ax, ay, dx, dy, bx, by)) {
            return true;
        }
        if (o3 == 0 && onSegment(cx, cy, ax, ay, dx, dy)) {
            return true;
        }
        return o4 == 0 && onSegment(cx, cy, bx, by, dx, dy);
    }

    private static int orientation(double px, double py, double qx, double qy, double rx, double ry) {
        double val = (qy - py) * (rx - qx) - (qx - px) * (ry - qy);
        if (Math.abs(val) <= 1e-12) {
            return 0;
        }
        return val > 0 ? 1 : 2;
    }

    private static boolean onSegment(double px, double py, double qx, double qy, double rx, double ry) {
        return qx <= Math.max(px, rx) + 1e-12 && qx >= Math.min(px, rx) - 1e-12
                && qy <= Math.max(py, ry) + 1e-12 && qy >= Math.min(py, ry) - 1e-12;
    }

    public record SampledPoint(double lat, double lon, double alt, int segmentIndex, double distanceFromStartM) {}
}
