package com.utm.intelligence.service.foresight;

import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.foresight.LatLonVm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class LocalAStarPathfinder {

    public static final double DEFAULT_CELL_SIZE_M = 75.0;
    public static final double DEFAULT_NFZ_BUFFER_M = 60.0;
    private static final int MAX_GRID_DIM = 40;
    private static final double MARGIN_M = 800.0;
    private static final double ALTITUDE_TOLERANCE_M = 10.0;
    // Pure tie-breaker for SERA.3210 right-turn preference without forcing longer detours around ED-269 prohibited NFZs
    private static final double SERA_LEFT_SIDE_BIAS = 0.015;
    private static final double EPS = 1e-12;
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
    private final double nfzBufferSq;

    public LocalAStarPathfinder(boolean enabled, double cellSizeM, double nfzBufferM) {
        this.enabled = enabled;
        this.cellSizeM = Math.max(25.0, cellSizeM);
        this.nfzBufferM = Math.max(0.0, nfzBufferM);
        this.nfzBufferSq = this.nfzBufferM * this.nfzBufferM;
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

    private record EnuRing(
            double[] xs,
            double[] ys,
            double minX,
            double maxX,
            double minY,
            double maxY) {
    }

    private record EnuPolygon(
            EnuRing exterior,
            EnuRing[] holes,
            double minX,
            double maxX,
            double minY,
            double maxY) {
    }

    public static final class SearchWorkspace {
        private final double refLat;
        private final double refLon;
        private final double cosRef;
        private final EnuPoint startEnu;
        private final EnuPoint goalEnu;
        private final double directDistM;
        private final double dirUx;
        private final double dirUy;
        private final EnuPoint cpaEnu;
        private final double searchMinX;
        private final double searchMinY;
        private final double stepM;
        private final int cols;
        private final int rows;
        private final int startCol;
        private final int startRow;
        private final int goalCol;
        private final int goalRow;
        private final List<EnuPolygon> relevantPolygons;
        // Lazy cell cache shared across lateral offset trials: 0 = unvisited, 1 = open, 2 = blocked
        private final byte[] cellState;
        private final double[] gScore;
        private final int[] cameFrom;
        private final int[] gEpoch;
        private final int[] closedEpoch;
        private final IndexedMinHeap openHeap;
        private int searchEpoch;

        private SearchWorkspace(
                double refLat,
                double refLon,
                double cosRef,
                EnuPoint startEnu,
                EnuPoint goalEnu,
                double directDistM,
                EnuPoint cpaEnu,
                double searchMinX,
                double searchMinY,
                double stepM,
                int cols,
                int rows,
                int startCol,
                int startRow,
                int goalCol,
                int goalRow,
                List<EnuPolygon> relevantPolygons) {
            this.refLat = refLat;
            this.refLon = refLon;
            this.cosRef = cosRef;
            this.startEnu = startEnu;
            this.goalEnu = goalEnu;
            this.directDistM = directDistM;
            this.dirUx = (goalEnu.x() - startEnu.x()) / directDistM;
            this.dirUy = (goalEnu.y() - startEnu.y()) / directDistM;
            this.cpaEnu = cpaEnu;
            this.searchMinX = searchMinX;
            this.searchMinY = searchMinY;
            this.stepM = stepM;
            this.cols = cols;
            this.rows = rows;
            this.startCol = startCol;
            this.startRow = startRow;
            this.goalCol = goalCol;
            this.goalRow = goalRow;
            this.relevantPolygons = relevantPolygons;
            int total = cols * rows;
            this.cellState = new byte[total];
            this.gScore = new double[total];
            this.cameFrom = new int[total];
            this.gEpoch = new int[total];
            this.closedEpoch = new int[total];
            this.openHeap = new IndexedMinHeap(total);
            this.searchEpoch = 0;
        }
    }

    public SearchWorkspace prepareWorkspace(
            double startLat,
            double startLon,
            double goalLat,
            double goalLon,
            double altitudeM,
            LatLonVm cpaPoint,
            List<AirspaceZoneClientVm> activeZones) {
        if (!enabled || activeZones == null || activeZones.isEmpty()) {
            return null;
        }

        double refLat = (startLat + goalLat) * 0.5;
        double refLon = (startLon + goalLon) * 0.5;
        double cosRef = Math.max(0.1, Math.cos(Math.toRadians(refLat)));

        EnuPoint startEnu = toEnu(startLat, startLon, refLat, refLon, cosRef);
        EnuPoint goalEnu = toEnu(goalLat, goalLon, refLat, refLon, cosRef);
        double directDistM = Math.hypot(goalEnu.x() - startEnu.x(), goalEnu.y() - startEnu.y());
        if (directDistM < 50.0) {
            return null;
        }

        EnuPoint cpaEnu = cpaPoint != null
                ? toEnu(cpaPoint.lat(), cpaPoint.lon(), refLat, refLon, cosRef)
                : null;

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
            return null;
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

        return new SearchWorkspace(
                refLat, refLon, cosRef, startEnu, goalEnu, directDistM, cpaEnu,
                searchMinX, searchMinY, stepM, cols, rows, startCol, startRow, goalCol, goalRow,
                relevantPolygons);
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
        SearchWorkspace workspace = prepareWorkspace(
                startLat, startLon, goalLat, goalLon, altitudeM, cpaPoint, activeZones);
        return findBypassPath(workspace, cpaRepulsionRadiusM, true);
    }

    public PathResult findBypassPath(
            SearchWorkspace ws,
            double cpaRepulsionRadiusM,
            boolean preferRightTurn) {
        if (ws == null) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        EnuPoint cpaEnu = ws.cpaEnu;
        double repulsionR = cpaEnu != null ? Math.max(0.0, cpaRepulsionRadiusM) : 0.0;
        double repulsionRSq = repulsionR * repulsionR;
        double biasRSq = (repulsionR * 2.0) * (repulsionR * 2.0);
        // Honor dynamic wind uncertainty tube clearance during path smoothing instead of capping at 220m
        double cpaHardSmoothRadiusM = cpaEnu != null ? Math.min(420.0, repulsionR * 0.72) : 0.0;

        int cols = ws.cols;
        int rows = ws.rows;
        int epoch = ++ws.searchEpoch;
        double[] gScore = ws.gScore;
        int[] cameFrom = ws.cameFrom;
        int[] gEpoch = ws.gEpoch;
        int[] closedEpoch = ws.closedEpoch;

        int startIdx = ws.startRow * cols + ws.startCol;
        int goalIdx = ws.goalRow * cols + ws.goalCol;
        gScore[startIdx] = 0.0;
        gEpoch[startIdx] = epoch;
        cameFrom[startIdx] = -1;

        IndexedMinHeap open = ws.openHeap;
        open.clear();
        open.pushOrDecrease(startIdx, octileDistance(ws.startCol, ws.startRow, ws.goalCol, ws.goalRow));

        boolean reached = false;
        while (!open.isEmpty()) {
            int curIdx = open.pollMin();
            if (curIdx == goalIdx) {
                reached = true;
                break;
            }
            closedEpoch[curIdx] = epoch;

            int curCol = curIdx % cols;
            int curRow = curIdx / cols;
            for (int d = 0; d < DX.length; d++) {
                int nc = curCol + DX[d];
                int nr = curRow + DY[d];
                if (nc < 0 || nc >= cols || nr < 0 || nr >= rows || isCellBlocked(ws, nc, nr)) {
                    continue;
                }
                if (DX[d] != 0 && DY[d] != 0
                        && (isCellBlocked(ws, curCol + DX[d], curRow) || isCellBlocked(ws, curCol, curRow + DY[d]))) {
                    continue;
                }
                int nIdx = nr * cols + nc;
                if (closedEpoch[nIdx] == epoch) {
                    continue;
                }

                double penalty = 0.0;
                if (cpaEnu != null && repulsionR > 1.0) {
                    double nx = ws.searchMinX + nc * ws.stepM;
                    double ny = ws.searchMinY + nr * ws.stepM;
                    double dxCpa = nx - cpaEnu.x();
                    double dyCpa = ny - cpaEnu.y();
                    double distCpaSq = dxCpa * dxCpa + dyCpa * dyCpa;
                    if (distCpaSq < repulsionRSq) {
                        penalty += 5.0 * (1.0 - Math.sqrt(distCpaSq) / repulsionR);
                    }
                    if (preferRightTurn && distCpaSq < biasRSq) {
                        double sideRight = dxCpa * ws.dirUy - dyCpa * ws.dirUx;
                        if (sideRight < 0.0) {
                            penalty += SERA_LEFT_SIDE_BIAS * STEP_COST[d];
                        }
                    }
                }
                double tentativeG = gScore[curIdx] + STEP_COST[d] + penalty;
                if (gEpoch[nIdx] != epoch || tentativeG < gScore[nIdx]) {
                    cameFrom[nIdx] = curIdx;
                    gScore[nIdx] = tentativeG;
                    gEpoch[nIdx] = epoch;
                    double f = tentativeG + octileDistance(nc, nr, ws.goalCol, ws.goalRow);
                    open.pushOrDecrease(nIdx, f);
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
            rawGridPoints.add(new EnuPoint(ws.searchMinX + tc * ws.stepM, ws.searchMinY + tr * ws.stepM));
            trace = cameFrom[trace];
        }
        Collections.reverse(rawGridPoints);
        if (!rawGridPoints.isEmpty()) {
            rawGridPoints.set(0, ws.startEnu);
            rawGridPoints.set(rawGridPoints.size() - 1, ws.goalEnu);
        }

        List<EnuPoint> smoothed = smoothPath(
                rawGridPoints, ws.relevantPolygons, cpaEnu, cpaHardSmoothRadiusM);
        List<EnuPoint> intermediate = capIntermediateWaypoints(
                smoothed, ws.startEnu, ws.goalEnu, 3, ws.relevantPolygons, cpaEnu, cpaHardSmoothRadiusM);
        if (intermediate.isEmpty()) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        List<LatLonVm> wps = new ArrayList<>(intermediate.size());
        for (EnuPoint p : intermediate) {
            wps.add(toLatLon(p.x(), p.y(), ws.refLat, ws.refLon, ws.cosRef));
        }

        double totalPathM = 0.0;
        EnuPoint prev = ws.startEnu;
        for (EnuPoint wp : intermediate) {
            totalPathM += Math.hypot(wp.x() - prev.x(), wp.y() - prev.y());
            prev = wp;
        }
        totalPathM += Math.hypot(ws.goalEnu.x() - prev.x(), ws.goalEnu.y() - prev.y());
        double addedKm = Math.max(0.0, (totalPathM - ws.directDistM) / 1000.0);

        return new PathResult(List.copyOf(wps), true, true, addedKm);
    }

    private boolean isCellBlocked(SearchWorkspace ws, int col, int row) {
        if ((col == ws.startCol && row == ws.startRow) || (col == ws.goalCol && row == ws.goalRow)) {
            return false;
        }
        int idx = row * ws.cols + col;
        byte state = ws.cellState[idx];
        if (state != 0) {
            return state == 2;
        }
        double cx = ws.searchMinX + col * ws.stepM;
        double cy = ws.searchMinY + row * ws.stepM;
        boolean blocked = isEnuBlocked(cx, cy, ws.relevantPolygons);
        ws.cellState[idx] = (byte) (blocked ? 2 : 1);
        return blocked;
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

            List<List<List<Double>>> rings = zone.geometry().coordinates();
            EnuRing exterior = flattenEnuRing(rings.getFirst(), refLat, refLon, cosRef);
            if (exterior == null) {
                continue;
            }
            if (exterior.maxX() + nfzBufferM < searchMinX || exterior.minX() - nfzBufferM > searchMaxX
                    || exterior.maxY() + nfzBufferM < searchMinY || exterior.minY() - nfzBufferM > searchMaxY) {
                continue;
            }
            EnuRing[] holes;
            if (rings.size() <= 1) {
                holes = new EnuRing[0];
            } else {
                List<EnuRing> holeList = new ArrayList<>(rings.size() - 1);
                for (int r = 1; r < rings.size(); r++) {
                    EnuRing hole = flattenEnuRing(rings.get(r), refLat, refLon, cosRef);
                    if (hole != null) {
                        holeList.add(hole);
                    }
                }
                holes = holeList.toArray(EnuRing[]::new);
            }
            result.add(new EnuPolygon(exterior, holes, exterior.minX(), exterior.maxX(), exterior.minY(), exterior.maxY()));
        }
        return result;
    }

    private static EnuRing flattenEnuRing(
            List<List<Double>> ring,
            double refLat,
            double refLon,
            double cosRef) {
        if (ring == null || ring.size() < 3) {
            return null;
        }
        double[] tmpX = new double[ring.size()];
        double[] tmpY = new double[ring.size()];
        int n = 0;
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (List<Double> coord : ring) {
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double x = (coord.get(0) - refLon) * 111320.0 * cosRef;
            double y = (coord.get(1) - refLat) * 111320.0;
            if (n > 0 && Math.abs(x - tmpX[n - 1]) <= 1e-6 && Math.abs(y - tmpY[n - 1]) <= 1e-6) {
                continue;
            }
            tmpX[n] = x;
            tmpY[n] = y;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            n++;
        }
        if (n > 1 && Math.abs(tmpX[n - 1] - tmpX[0]) <= 1e-6 && Math.abs(tmpY[n - 1] - tmpY[0]) <= 1e-6) {
            n--;
        }
        if (n < 3) {
            return null;
        }
        double[] xs = n == tmpX.length ? tmpX : Arrays.copyOf(tmpX, n);
        double[] ys = n == tmpY.length ? tmpY : Arrays.copyOf(tmpY, n);
        return new EnuRing(xs, ys, minX, maxX, minY, maxY);
    }

    private List<EnuPoint> smoothPath(
            List<EnuPoint> raw,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM) {
        if (raw.size() <= 2) {
            return raw;
        }
        List<EnuPoint> smoothed = new ArrayList<>();
        int anchorIdx = 0;
        smoothed.add(raw.getFirst());

        while (anchorIdx < raw.size() - 1) {
            int farthest = anchorIdx + 1;
            for (int cand = raw.size() - 1; cand > anchorIdx + 1; cand--) {
                if (hasLineOfSight(raw.get(anchorIdx), raw.get(cand), polygons, cpaEnu, cpaClearanceRadiusM)) {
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
            double cpaClearanceRadiusM) {
        double ax = a.x();
        double ay = a.y();
        double bx = b.x();
        double by = b.y();
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1e-6) {
            return true;
        }

        if (cpaEnu != null && cpaClearanceRadiusM > 1.0) {
            double cpaRSq = cpaClearanceRadiusM * cpaClearanceRadiusM;
            double daSq = (ax - cpaEnu.x()) * (ax - cpaEnu.x()) + (ay - cpaEnu.y()) * (ay - cpaEnu.y());
            double dbSq = (bx - cpaEnu.x()) * (bx - cpaEnu.x()) + (by - cpaEnu.y()) * (by - cpaEnu.y());
            if (daSq > cpaRSq && dbSq > cpaRSq
                    && pointToSegmentDistanceSq(cpaEnu.x(), cpaEnu.y(), ax, ay, bx, by) < cpaRSq) {
                return false;
            }
        }

        double segMinX = Math.min(ax, bx);
        double segMaxX = Math.max(ax, bx);
        double segMinY = Math.min(ay, by);
        double segMaxY = Math.max(ay, by);

        for (EnuPolygon poly : polygons) {
            if (segMaxX < poly.minX() - nfzBufferM || segMinX > poly.maxX() + nfzBufferM
                    || segMaxY < poly.minY() - nfzBufferM || segMinY > poly.maxY() + nfzBufferM) {
                continue;
            }
            if (segmentEntersPolygonInterior(ax, ay, bx, by, segMinX, segMaxX, segMinY, segMaxY, poly)) {
                return false;
            }
            if (nfzBufferSq > 0.0) {
                double tStart = isEnuPointBlockedByPolygon(ax, ay, poly) ? 0.05 : 0.0;
                double tEnd = isEnuPointBlockedByPolygon(bx, by, poly) ? 0.95 : 1.0;
                if (tStart < tEnd) {
                    double sx1 = ax + tStart * dx;
                    double sy1 = ay + tStart * dy;
                    double sx2 = ax + tEnd * dx;
                    double sy2 = ay + tEnd * dy;
                    if (ringWithinBufferOfSegment(sx1, sy1, sx2, sy2, poly.exterior(), nfzBufferM, nfzBufferSq)) {
                        return false;
                    }
                    for (EnuRing hole : poly.holes()) {
                        if (ringWithinBufferOfSegment(sx1, sy1, sx2, sy2, hole, nfzBufferM, nfzBufferSq)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private List<EnuPoint> capIntermediateWaypoints(
            List<EnuPoint> smoothed,
            EnuPoint startEnu,
            EnuPoint goalEnu,
            int maxIntermediate,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM) {
        if (smoothed.size() <= 2) {
            return List.of();
        }
        List<EnuPoint> chain = new ArrayList<>(smoothed.size());
        chain.add(startEnu);
        for (int i = 1; i < smoothed.size() - 1; i++) {
            chain.add(smoothed.get(i));
        }
        chain.add(goalEnu);

        for (int i = 1; i < chain.size() - 1; ) {
            EnuPoint p = chain.get(i);
            double distStartSq = (p.x() - startEnu.x()) * (p.x() - startEnu.x())
                    + (p.y() - startEnu.y()) * (p.y() - startEnu.y());
            double distGoalSq = (p.x() - goalEnu.x()) * (p.x() - goalEnu.x())
                    + (p.y() - goalEnu.y()) * (p.y() - goalEnu.y());
            if ((distStartSq <= 625.0 || distGoalSq <= 625.0)
                    && hasLineOfSight(chain.get(i - 1), chain.get(i + 1), polygons, cpaEnu, cpaClearanceRadiusM)) {
                chain.remove(i);
            } else {
                i++;
            }
        }

        while (chain.size() - 2 > maxIntermediate) {
            int bestDropIdx = -1;
            double bestDetourDelta = Double.POSITIVE_INFINITY;
            for (int i = 1; i < chain.size() - 1; i++) {
                EnuPoint prev = chain.get(i - 1);
                EnuPoint cur = chain.get(i);
                EnuPoint next = chain.get(i + 1);
                if (!hasLineOfSight(prev, next, polygons, cpaEnu, cpaClearanceRadiusM)) {
                    continue;
                }
                double detourDelta = Math.hypot(cur.x() - prev.x(), cur.y() - prev.y())
                        + Math.hypot(next.x() - cur.x(), next.y() - cur.y())
                        - Math.hypot(next.x() - prev.x(), next.y() - prev.y());
                if (detourDelta < bestDetourDelta) {
                    bestDetourDelta = detourDelta;
                    bestDropIdx = i;
                }
            }
            if (bestDropIdx < 0) {
                break;
            }
            chain.remove(bestDropIdx);
        }

        if (chain.size() <= 2) {
            return List.of();
        }
        return new ArrayList<>(chain.subList(1, chain.size() - 1));
    }

    private boolean isEnuBlocked(double x, double y, List<EnuPolygon> polygons) {
        for (EnuPolygon poly : polygons) {
            if (isEnuPointBlockedByPolygon(x, y, poly)) {
                return true;
            }
        }
        return false;
    }

    private boolean isEnuPointBlockedByPolygon(double x, double y, EnuPolygon poly) {
        if (x < poly.minX() - nfzBufferM || x > poly.maxX() + nfzBufferM
                || y < poly.minY() - nfzBufferM || y > poly.maxY() + nfzBufferM) {
            return false;
        }
        if (isPointInEnuPolygon(x, y, poly)) {
            return true;
        }
        if (nfzBufferSq > 0.0) {
            if (minDistSqToRingEdges(x, y, poly.exterior()) < nfzBufferSq) {
                return true;
            }
            for (EnuRing hole : poly.holes()) {
                if (x >= hole.minX() - nfzBufferM && x <= hole.maxX() + nfzBufferM
                        && y >= hole.minY() - nfzBufferM && y <= hole.maxY() + nfzBufferM
                        && minDistSqToRingEdges(x, y, hole) < nfzBufferSq) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isPointInEnuPolygon(double px, double py, EnuPolygon poly) {
        if (!isPointInEnuRing(px, py, poly.exterior())) {
            return false;
        }
        for (EnuRing hole : poly.holes()) {
            if (isPointInEnuRing(px, py, hole)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isPointInEnuRing(double px, double py, EnuRing ring) {
        if (px < ring.minX() || px > ring.maxX() || py < ring.minY() || py > ring.maxY()) {
            return false;
        }
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        boolean inside = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = xs[i];
            double yi = ys[i];
            double xj = xs[j];
            double yj = ys[j];
            boolean intersect = ((yi > py) != (yj > py))
                    && (px < (xj - xi) * (py - yi) / (yj - yi) + xi);
            if (intersect) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static boolean segmentEntersPolygonInterior(
            double ax,
            double ay,
            double bx,
            double by,
            double segMinX,
            double segMaxX,
            double segMinY,
            double segMaxY,
            EnuPolygon poly) {
        if (segMaxX < poly.minX() - EPS || segMinX > poly.maxX() + EPS
                || segMaxY < poly.minY() - EPS || segMinY > poly.maxY() + EPS) {
            return false;
        }
        double dx = bx - ax;
        double dy = by - ay;
        double[] ts = new double[16];
        int[] countBox = new int[]{2};
        ts[0] = 0.0;
        ts[1] = 1.0;

        ts = collectEnuRingCrossings(ax, ay, dx, dy, segMinX, segMaxX, segMinY, segMaxY,
                poly.exterior(), ts, countBox);
        for (EnuRing hole : poly.holes()) {
            ts = collectEnuRingCrossings(ax, ay, dx, dy, segMinX, segMaxX, segMinY, segMaxY,
                    hole, ts, countBox);
        }
        int count = countBox[0];
        Arrays.sort(ts, 0, count);
        double prevT = ts[0];
        for (int k = 1; k < count; k++) {
            double nextT = ts[k];
            if (nextT - prevT <= 1e-9) {
                continue;
            }
            double midT = 0.5 * (prevT + nextT);
            if (isPointInEnuPolygon(ax + midT * dx, ay + midT * dy, poly)) {
                return true;
            }
            prevT = nextT;
        }
        return false;
    }

    private static double[] collectEnuRingCrossings(
            double ax,
            double ay,
            double dx,
            double dy,
            double segMinX,
            double segMaxX,
            double segMinY,
            double segMaxY,
            EnuRing ring,
            double[] ts,
            int[] countBox) {
        if (segMaxX < ring.minX() - EPS || segMinX > ring.maxX() + EPS
                || segMaxY < ring.minY() - EPS || segMinY > ring.maxY() + EPS) {
            return ts;
        }
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            double cx = xs[i];
            double cy = ys[i];
            double ex = xs[next] - cx;
            double ey = ys[next] - cy;
            double rxs = dx * ey - dy * ex;
            if (Math.abs(rxs) <= 1e-12) {
                continue;
            }
            double qpx = cx - ax;
            double qpy = cy - ay;
            double t = (qpx * ey - qpy * ex) / rxs;
            if (t < -1e-9 || t > 1.0 + 1e-9) {
                continue;
            }
            double u = (qpx * dy - qpy * dx) / rxs;
            if (u < -1e-9 || u > 1.0 + 1e-9) {
                continue;
            }
            int c = countBox[0];
            if (c == ts.length) {
                ts = Arrays.copyOf(ts, ts.length * 2);
            }
            ts[c] = Math.max(0.0, Math.min(1.0, t));
            countBox[0] = c + 1;
        }
        return ts;
    }

    private static boolean ringWithinBufferOfSegment(
            double ax,
            double ay,
            double bx,
            double by,
            EnuRing ring,
            double buf,
            double bufferSq) {
        if (Math.max(ax, bx) < ring.minX() - buf || Math.min(ax, bx) > ring.maxX() + buf
                || Math.max(ay, by) < ring.minY() - buf || Math.min(ay, by) > ring.maxY() + buf) {
            return false;
        }
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            if (segmentToSegmentDistanceSq(ax, ay, bx, by, xs[i], ys[i], xs[next], ys[next]) < bufferSq) {
                return true;
            }
        }
        return false;
    }

    private static double minDistSqToRingEdges(double px, double py, EnuRing ring) {
        double minDistSq = Double.MAX_VALUE;
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            double dSq = pointToSegmentDistanceSq(px, py, xs[i], ys[i], xs[next], ys[next]);
            if (dSq < minDistSq) {
                minDistSq = dSq;
            }
        }
        return minDistSq;
    }

    private static double pointToSegmentDistanceSq(
            double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1e-9) {
            double rx = px - ax;
            double ry = py - ay;
            return rx * rx + ry * ry;
        }
        double t = Math.max(0.0, Math.min(1.0, ((px - ax) * dx + (py - ay) * dy) / lenSq));
        double rx = px - (ax + t * dx);
        double ry = py - (ay + t * dy);
        return rx * rx + ry * ry;
    }

    private static double segmentToSegmentDistanceSq(
            double ax, double ay, double bx, double by,
            double cx, double cy, double dx, double dy) {
        if (segmentsIntersect(ax, ay, bx, by, cx, cy, dx, dy)) {
            return 0.0;
        }
        double d1 = pointToSegmentDistanceSq(ax, ay, cx, cy, dx, dy);
        double d2 = pointToSegmentDistanceSq(bx, by, cx, cy, dx, dy);
        double d3 = pointToSegmentDistanceSq(cx, cy, ax, ay, bx, by);
        double d4 = pointToSegmentDistanceSq(dx, dy, ax, ay, bx, by);
        return Math.min(Math.min(d1, d2), Math.min(d3, d4));
    }

    private static boolean segmentsIntersect(
            double ax, double ay, double bx, double by,
            double cx, double cy, double dx, double dy) {
        int o1 = orient(ax, ay, bx, by, cx, cy);
        int o2 = orient(ax, ay, bx, by, dx, dy);
        int o3 = orient(cx, cy, dx, dy, ax, ay);
        int o4 = orient(cx, cy, dx, dy, bx, by);
        if (o1 != o2 && o3 != o4) {
            return true;
        }
        if (o1 == 0 && onSeg(ax, ay, cx, cy, bx, by)) return true;
        if (o2 == 0 && onSeg(ax, ay, dx, dy, bx, by)) return true;
        if (o3 == 0 && onSeg(cx, cy, ax, ay, dx, dy)) return true;
        return o4 == 0 && onSeg(cx, cy, bx, by, dx, dy);
    }

    private static int orient(double px, double py, double qx, double qy, double rx, double ry) {
        double val = (qy - py) * (rx - qx) - (qx - px) * (ry - qy);
        if (Math.abs(val) <= 1e-9) {
            return 0;
        }
        return val > 0.0 ? 1 : 2;
    }

    private static boolean onSeg(double px, double py, double qx, double qy, double rx, double ry) {
        return qx <= Math.max(px, rx) + 1e-9 && qx >= Math.min(px, rx) - 1e-9
                && qy <= Math.max(py, ry) + 1e-9 && qy >= Math.min(py, ry) - 1e-9;
    }

    private static final class IndexedMinHeap {
        private final int[] nodes;
        private final double[] keys;
        private final int[] pos;
        private int size;

        IndexedMinHeap(int capacity) {
            this.nodes = new int[capacity];
            this.keys = new double[capacity];
            this.pos = new int[capacity];
            Arrays.fill(this.pos, -1);
            this.size = 0;
        }

        void clear() {
            for (int i = 0; i < size; i++) {
                pos[nodes[i]] = -1;
            }
            size = 0;
        }

        boolean isEmpty() {
            return size == 0;
        }

        void pushOrDecrease(int node, double key) {
            int p = pos[node];
            if (p >= 0) {
                if (key < keys[p]) {
                    keys[p] = key;
                    siftUp(p);
                }
                return;
            }
            int idx = size++;
            nodes[idx] = node;
            keys[idx] = key;
            pos[node] = idx;
            siftUp(idx);
        }

        int pollMin() {
            int minNode = nodes[0];
            pos[minNode] = -1;
            size--;
            if (size > 0) {
                int lastNode = nodes[size];
                nodes[0] = lastNode;
                keys[0] = keys[size];
                pos[lastNode] = 0;
                siftDown(0);
            }
            return minNode;
        }

        private void siftUp(int i) {
            int node = nodes[i];
            double key = keys[i];
            while (i > 0) {
                int parent = (i - 1) >>> 1;
                if (key >= keys[parent]) {
                    break;
                }
                int pNode = nodes[parent];
                nodes[i] = pNode;
                keys[i] = keys[parent];
                pos[pNode] = i;
                i = parent;
            }
            nodes[i] = node;
            keys[i] = key;
            pos[node] = i;
        }

        private void siftDown(int i) {
            int node = nodes[i];
            double key = keys[i];
            int half = size >>> 1;
            while (i < half) {
                int child = (i << 1) + 1;
                int right = child + 1;
                if (right < size && keys[right] < keys[child]) {
                    child = right;
                }
                if (key <= keys[child]) {
                    break;
                }
                int cNode = nodes[child];
                nodes[i] = cNode;
                keys[i] = keys[child];
                pos[cNode] = i;
                i = child;
            }
            nodes[i] = node;
            keys[i] = key;
            pos[node] = i;
        }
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
