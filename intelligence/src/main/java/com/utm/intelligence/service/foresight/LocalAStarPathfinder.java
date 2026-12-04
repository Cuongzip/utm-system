package com.utm.intelligence.service.foresight;

import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.foresight.LatLonVm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;

public final class LocalAStarPathfinder {

    public static final double DEFAULT_CELL_SIZE_M = 75.0;
    public static final double DEFAULT_NFZ_BUFFER_M = 60.0;
    private static final int MAX_GRID_DIM = 40;
    private static final double MARGIN_M = 800.0;
    private static final double ALTITUDE_TOLERANCE_M = 10.0;
    private static final Set<String> RESTRICTED_TYPES = Set.of(
            "no_fly_zone",
            "prohibited",
            "restricted",
            "emergency_exclusion",
            "temporary_restriction");

    private static final int[] DX = { 1, -1, 0, 0, 1, 1, -1, -1 };
    private static final int[] DY = { 0, 0, 1, -1, 1, -1, 1, -1 };
    private static final double[] STEP_COST = {
            1.0, 1.0, 1.0, 1.0,
            1.41421356, 1.41421356, 1.41421356, 1.41421356
    };

    private final boolean enabled;
    private final double cellSizeM;
    private final double nfzBufferM;

    public LocalAStarPathfinder(boolean enabled, double cellSizeM, double nfzBufferM) {
        this.enabled = enabled;
        this.cellSizeM = Math.max(25.0, cellSizeM);
        this.nfzBufferM = Math.max(0.0, nfzBufferM);
    }

    public LocalAStarPathfinder() {
        this(true, DEFAULT_CELL_SIZE_M, DEFAULT_NFZ_BUFFER_M);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public record PathResult(
            List<LatLonVm> waypoints,
            boolean found,
            boolean usedAStar,
            double addedPathKm
    ) {
    }

    private record EnuPoint(double x, double y) {
    }

    private record EnuPolygon(List<EnuPoint> vertices, double minX, double maxX, double minY, double maxY) {
    }

    private record AStarNode(int idx, double fCost) {
    }

    public PathResult findBypassPath(
            double startLat,
            double startLon,
            double goalLat,
            double goalLon,
            double altitudeM,
            LatLonVm cpaPoint,
            double cpaRepulsionRadiusM,
            List<AirspaceZoneClientVm> activeZones) {
        if (!enabled || activeZones == null || activeZones.isEmpty()) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        double refLat = (startLat + goalLat) / 2.0;
        double refLon = (startLon + goalLon) / 2.0;
        double cosRef = Math.max(0.1, Math.cos(Math.toRadians(refLat)));

        EnuPoint startEnu = toEnu(startLat, startLon, refLat, refLon, cosRef);
        EnuPoint goalEnu = toEnu(goalLat, goalLon, refLat, refLon, cosRef);
        double directDistM = Math.hypot(goalEnu.x() - startEnu.x(), goalEnu.y() - startEnu.y());
        if (directDistM < 50.0) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        EnuPoint cpaEnu = cpaPoint != null
                ? toEnu(cpaPoint.lat(), cpaPoint.lon(), refLat, refLon, cosRef)
                : null;
        double repulsionR = cpaEnu != null ? Math.max(0.0, cpaRepulsionRadiusM) : 0.0;
        double cpaHardSmoothRadiusM = cpaEnu != null ? Math.min(220.0, repulsionR * 0.7) : 0.0;

        double searchMinX = Math.min(startEnu.x(), goalEnu.x()) - MARGIN_M;
        double searchMaxX = Math.max(startEnu.x(), goalEnu.x()) + MARGIN_M;
        double searchMinY = Math.min(startEnu.y(), goalEnu.y()) - MARGIN_M;
        double searchMaxY = Math.max(startEnu.y(), goalEnu.y()) + MARGIN_M;
        if (cpaEnu != null) {
            searchMinX = Math.min(searchMinX, cpaEnu.x() - MARGIN_M);
            searchMaxX = Math.max(searchMaxX, cpaEnu.x() + MARGIN_M);
            searchMinY = Math.min(searchMinY, cpaEnu.y() - MARGIN_M);
            searchMaxY = Math.max(searchMaxY, cpaEnu.y() + MARGIN_M);
        }

        List<EnuPolygon> relevantPolygons = extractRelevantPolygons(
                activeZones, altitudeM, refLat, refLon, cosRef,
                searchMinX, searchMaxX, searchMinY, searchMaxY);
        if (relevantPolygons.isEmpty()) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        double spanX = Math.max(cellSizeM * 4.0, searchMaxX - searchMinX);
        double spanY = Math.max(cellSizeM * 4.0, searchMaxY - searchMinY);
        double stepM = Math.max(cellSizeM, Math.max(spanX, spanY) / (MAX_GRID_DIM - 1));
        int cols = Math.min(MAX_GRID_DIM, Math.max(3, (int) Math.ceil(spanX / stepM) + 1));
        int rows = Math.min(MAX_GRID_DIM, Math.max(3, (int) Math.ceil(spanY / stepM) + 1));

        int startCol = clampIndex((int) Math.round((startEnu.x() - searchMinX) / stepM), cols);
        int startRow = clampIndex((int) Math.round((startEnu.y() - searchMinY) / stepM), rows);
        int goalCol = clampIndex((int) Math.round((goalEnu.x() - searchMinX) / stepM), cols);
        int goalRow = clampIndex((int) Math.round((goalEnu.y() - searchMinY) / stepM), rows);

        boolean[][] blocked = new boolean[cols][rows];
        for (int c = 0; c < cols; c++) {
            double cx = searchMinX + c * stepM;
            for (int r = 0; r < rows; r++) {
                if ((c == startCol && r == startRow) || (c == goalCol && r == goalRow)) {
                    continue;
                }
                double cy = searchMinY + r * stepM;
                blocked[c][r] = isEnuBlocked(cx, cy, relevantPolygons);
            }
        }

        int total = cols * rows;
        double[] gScore = new double[total];
        int[] cameFrom = new int[total];
        boolean[] closed = new boolean[total];
        for (int i = 0; i < total; i++) {
            gScore[i] = Double.POSITIVE_INFINITY;
            cameFrom[i] = -1;
        }

        int startIdx = startRow * cols + startCol;
        int goalIdx = goalRow * cols + goalCol;
        gScore[startIdx] = 0.0;

        PriorityQueue<AStarNode> open = new PriorityQueue<>(Comparator.comparingDouble(AStarNode::fCost));
        open.add(new AStarNode(startIdx, octileDistance(startCol, startRow, goalCol, goalRow)));

        boolean reached = false;
        while (!open.isEmpty()) {
            AStarNode current = open.poll();
            int curIdx = current.idx();
            if (closed[curIdx]) {
                continue;
            }
            if (curIdx == goalIdx) {
                reached = true;
                break;
            }
            closed[curIdx] = true;

            int curCol = curIdx % cols;
            int curRow = curIdx / cols;
            for (int d = 0; d < DX.length; d++) {
                int nc = curCol + DX[d];
                int nr = curRow + DY[d];
                if (nc < 0 || nc >= cols || nr < 0 || nr >= rows || blocked[nc][nr]) {
                    continue;
                }
                if (DX[d] != 0 && DY[d] != 0 && (blocked[curCol + DX[d]][curRow] || blocked[curCol][curRow + DY[d]])) {
                    continue;
                }
                int nIdx = nr * cols + nc;
                if (closed[nIdx]) {
                    continue;
                }

                double penalty = 0.0;
                if (cpaEnu != null && repulsionR > 1.0) {
                    double nx = searchMinX + nc * stepM;
                    double ny = searchMinY + nr * stepM;
                    double distCpa = Math.hypot(nx - cpaEnu.x(), ny - cpaEnu.y());
                    if (distCpa < repulsionR) {
                        penalty = 5.0 * (1.0 - distCpa / repulsionR);
                    }
                }
                double tentativeG = gScore[curIdx] + STEP_COST[d] + penalty;
                if (tentativeG < gScore[nIdx]) {
                    cameFrom[nIdx] = curIdx;
                    gScore[nIdx] = tentativeG;
                    double f = tentativeG + octileDistance(nc, nr, goalCol, goalRow);
                    open.add(new AStarNode(nIdx, f));
                }
            }
        }

        if (!reached) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        List<EnuPoint> rawGridPoints = new ArrayList<>();
        int trace = goalIdx;
        while (trace != -1) {
            int tc = trace % cols;
            int tr = trace / cols;
            rawGridPoints.add(new EnuPoint(searchMinX + tc * stepM, searchMinY + tr * stepM));
            trace = cameFrom[trace];
        }
        Collections.reverse(rawGridPoints);
        if (!rawGridPoints.isEmpty()) {
            rawGridPoints.set(0, startEnu);
            rawGridPoints.set(rawGridPoints.size() - 1, goalEnu);
        }

        List<EnuPoint> smoothed = smoothPath(
                rawGridPoints, relevantPolygons, cpaEnu, cpaHardSmoothRadiusM, stepM);
        List<EnuPoint> intermediate = capIntermediateWaypoints(smoothed, startEnu, goalEnu, 3);
        if (intermediate.isEmpty()) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        List<LatLonVm> wps = intermediate.stream()
                .map(p -> toLatLon(p.x(), p.y(), refLat, refLon, cosRef))
                .toList();

        double totalPathM = 0.0;
        EnuPoint prev = startEnu;
        for (EnuPoint wp : intermediate) {
            totalPathM += Math.hypot(wp.x() - prev.x(), wp.y() - prev.y());
            prev = wp;
        }
        totalPathM += Math.hypot(goalEnu.x() - prev.x(), goalEnu.y() - prev.y());
        double addedKm = Math.max(0.0, (totalPathM - directDistM) / 1000.0);

        return new PathResult(List.copyOf(wps), true, true, addedKm);
    }

    private List<EnuPolygon> extractRelevantPolygons(
            List<AirspaceZoneClientVm> activeZones,
            double altitudeM,
            double refLat,
            double refLon,
            double cosRef,
            double searchMinX,
            double searchMaxX,
            double searchMinY,
            double searchMaxY) {
        List<EnuPolygon> result = new ArrayList<>();
        for (AirspaceZoneClientVm zone : activeZones) {
            if (zone == null || zone.geometry() == null || zone.geometry().coordinates() == null
                    || zone.geometry().coordinates().isEmpty()) {
                continue;
            }
            if (zone.status() != null && !"active".equalsIgnoreCase(zone.status().trim())) {
                continue;
            }
            String zoneType = zone.zoneType() != null ? zone.zoneType().trim().toLowerCase(Locale.ROOT) : "";
            if (!RESTRICTED_TYPES.contains(zoneType)) {
                continue;
            }
            double floor = zone.altitudeFloor() != null ? zone.altitudeFloor() : 0.0;
            double ceiling = zone.altitudeCeiling() != null ? zone.altitudeCeiling() : Double.MAX_VALUE;
            if (altitudeM < floor - ALTITUDE_TOLERANCE_M || altitudeM > ceiling + ALTITUDE_TOLERANCE_M) {
                continue;
            }

            List<List<Double>> outerRing = zone.geometry().coordinates().getFirst();
            if (outerRing == null || outerRing.size() < 3) {
                continue;
            }
            List<EnuPoint> vertices = new ArrayList<>(outerRing.size());
            double minX = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (List<Double> coord : outerRing) {
                if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                    continue;
                }
                EnuPoint p = toEnu(coord.get(1), coord.get(0), refLat, refLon, cosRef);
                vertices.add(p);
                minX = Math.min(minX, p.x());
                maxX = Math.max(maxX, p.x());
                minY = Math.min(minY, p.y());
                maxY = Math.max(maxY, p.y());
            }
            if (vertices.size() < 3) {
                continue;
            }
            if (maxX + nfzBufferM < searchMinX || minX - nfzBufferM > searchMaxX
                    || maxY + nfzBufferM < searchMinY || minY - nfzBufferM > searchMaxY) {
                continue;
            }
            result.add(new EnuPolygon(List.copyOf(vertices), minX, maxX, minY, maxY));
        }
        return result;
    }

    private List<EnuPoint> smoothPath(
            List<EnuPoint> raw,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM,
            double stepM) {
        if (raw.size() <= 2) {
            return raw;
        }
        List<EnuPoint> smoothed = new ArrayList<>();
        int anchorIdx = 0;
        smoothed.add(raw.getFirst());

        while (anchorIdx < raw.size() - 1) {
            int farthest = anchorIdx + 1;
            for (int cand = raw.size() - 1; cand > anchorIdx + 1; cand--) {
                if (hasLineOfSight(raw.get(anchorIdx), raw.get(cand), polygons, cpaEnu, cpaClearanceRadiusM, stepM)) {
                    farthest = cand;
                    break;
                }
            }
            smoothed.add(raw.get(farthest));
            anchorIdx = farthest;
        }
        return smoothed;
    }

    private boolean hasLineOfSight(
            EnuPoint a,
            EnuPoint b,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM,
            double stepM) {
        double dist = Math.hypot(b.x() - a.x(), b.y() - a.y());
        if (dist < 1e-3) {
            return true;
        }
        double sampleStep = Math.max(15.0, stepM * 0.45);
        int samples = Math.max(2, (int) Math.ceil(dist / sampleStep));
        boolean checkCpa = cpaEnu != null && cpaClearanceRadiusM > 1.0
                && Math.hypot(a.x() - cpaEnu.x(), a.y() - cpaEnu.y()) > cpaClearanceRadiusM
                && Math.hypot(b.x() - cpaEnu.x(), b.y() - cpaEnu.y()) > cpaClearanceRadiusM;

        for (int i = 1; i < samples; i++) {
            double t = (double) i / samples;
            double sx = a.x() + t * (b.x() - a.x());
            double sy = a.y() + t * (b.y() - a.y());
            if (isEnuBlocked(sx, sy, polygons)) {
                return false;
            }
            if (checkCpa && Math.hypot(sx - cpaEnu.x(), sy - cpaEnu.y()) < cpaClearanceRadiusM) {
                return false;
            }
        }
        return true;
    }

    private List<EnuPoint> capIntermediateWaypoints(
            List<EnuPoint> smoothed,
            EnuPoint startEnu,
            EnuPoint goalEnu,
            int maxIntermediate) {
        if (smoothed.size() <= 2) {
            return List.of();
        }
        List<EnuPoint> mids = new ArrayList<>();
        for (int i = 1; i < smoothed.size() - 1; i++) {
            EnuPoint p = smoothed.get(i);
            if (Math.hypot(p.x() - startEnu.x(), p.y() - startEnu.y()) > 25.0
                    && Math.hypot(p.x() - goalEnu.x(), p.y() - goalEnu.y()) > 25.0) {
                mids.add(p);
            }
        }
        if (mids.size() <= maxIntermediate) {
            return mids;
        }
        List<EnuPoint> reduced = new ArrayList<>(maxIntermediate);
        for (int k = 0; k < maxIntermediate; k++) {
            int idx = (int) Math.round((double) k * (mids.size() - 1) / (maxIntermediate - 1));
            EnuPoint pt = mids.get(idx);
            if (reduced.isEmpty() || !reduced.getLast().equals(pt)) {
                reduced.add(pt);
            }
        }
        return reduced;
    }

    private boolean isEnuBlocked(double x, double y, List<EnuPolygon> polygons) {
        for (EnuPolygon poly : polygons) {
            if (x < poly.minX() - nfzBufferM || x > poly.maxX() + nfzBufferM
                    || y < poly.minY() - nfzBufferM || y > poly.maxY() + nfzBufferM) {
                continue;
            }
            if (isPointInPolygon(x, y, poly.vertices())) {
                return true;
            }
            if (nfzBufferM > 0.0 && distanceToPolygonEdges(x, y, poly.vertices()) < nfzBufferM) {
                return true;
            }
        }
        return false;
    }

    static boolean isPointInPolygon(double px, double py, List<EnuPoint> vertices) {
        boolean inside = false;
        int n = vertices.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = vertices.get(i).x();
            double yi = vertices.get(i).y();
            double xj = vertices.get(j).x();
            double yj = vertices.get(j).y();
            boolean intersect = ((yi > py) != (yj > py))
                    && (px < (xj - xi) * (py - yi) / ((yj - yi) + 1e-12) + xi);
            if (intersect) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static double distanceToPolygonEdges(double px, double py, List<EnuPoint> vertices) {
        double minDist = Double.MAX_VALUE;
        int n = vertices.size();
        for (int i = 0; i < n; i++) {
            EnuPoint a = vertices.get(i);
            EnuPoint b = vertices.get((i + 1) % n);
            minDist = Math.min(minDist, pointToSegmentDistance(px, py, a.x(), a.y(), b.x(), b.y()));
        }
        return minDist;
    }

    private static double pointToSegmentDistance(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1e-9) {
            return Math.hypot(px - ax, py - ay);
        }
        double t = Math.max(0.0, Math.min(1.0, ((px - ax) * dx + (py - ay) * dy) / lenSq));
        return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    private static double octileDistance(int c1, int r1, int c2, int r2) {
        int dx = Math.abs(c1 - c2);
        int dy = Math.abs(r1 - r2);
        return Math.max(dx, dy) + 0.41421356 * Math.min(dx, dy);
    }

    private static int clampIndex(int idx, int size) {
        return Math.max(0, Math.min(size - 1, idx));
    }

    private static EnuPoint toEnu(double lat, double lon, double refLat, double refLon, double cosRef) {
        double x = (lon - refLon) * 111320.0 * cosRef;
        double y = (lat - refLat) * 111320.0;
        return new EnuPoint(x, y);
    }

    private static LatLonVm toLatLon(double x, double y, double refLat, double refLon, double cosRef) {
        double lat = refLat + (y / 111320.0);
        double lon = refLon + (x / (111320.0 * cosRef));
        return new LatLonVm(Math.round(lat * 1e6) / 1e6, Math.round(lon * 1e6) / 1e6);
    }
}
