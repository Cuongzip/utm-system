package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.AStarGeometryOps.EnuPoint;
import com.utm.intelligence.foresight.domain.AStarGeometryOps.EnuPolygon;
import com.utm.intelligence.foresight.domain.AStarGeometryOps.EnuRing;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.RestrictedZone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class AStarGridBuilder {

    private static final int MAX_GRID_DIM = 40;
    private static final double MARGIN_M = 800.0;
    private static final double ALTITUDE_TOLERANCE_M = 10.0;
    private static final Set<String> RESTRICTED_TYPES = Set.of(
            "no_fly_zone",
            "prohibited",
            "restricted",
            "emergency_exclusion",
            "temporary_restriction");

    private final double cellSizeM;
    private final double nfzBufferM;

    public AStarGridBuilder(double cellSizeM, double nfzBufferM) {
        this.cellSizeM = Math.max(25.0, cellSizeM);
        this.nfzBufferM = Math.max(0.0, nfzBufferM);
    }

    public static final class SearchWorkspace {
        final double refLat;
        final double refLon;
        final double cosRef;
        final EnuPoint startEnu;
        final EnuPoint goalEnu;
        final double directDistM;
        final double dirUx;
        final double dirUy;
        final EnuPoint cpaEnu;
        final double searchMinX;
        final double searchMinY;
        final double stepM;
        final int cols;
        final int rows;
        final int startCol;
        final int startRow;
        final int goalCol;
        final int goalRow;
        final List<EnuPolygon> relevantPolygons;
        final byte[] cellState;
        final double[] gScore;
        final int[] cameFrom;
        final int[] gEpoch;
        final int[] closedEpoch;
        final AStarSearchKernel.IndexedMinHeap openHeap;
        int searchEpoch;

        SearchWorkspace(
                double refLat, double refLon, double cosRef,
                EnuPoint startEnu, EnuPoint goalEnu, double directDistM, EnuPoint cpaEnu,
                double searchMinX, double searchMinY, double stepM,
                int cols, int rows, int startCol, int startRow, int goalCol, int goalRow,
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
            this.openHeap = new AStarSearchKernel.IndexedMinHeap(total);
            this.searchEpoch = 0;
        }
    }

    public SearchWorkspace prepareWorkspace(
            double startLat, double startLon,
            double goalLat, double goalLon,
            double altitudeM,
            GeoPoint cpaPoint,
            List<RestrictedZone> activeZones) {
        if (activeZones == null || activeZones.isEmpty()) {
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

    private List<EnuPolygon> extractRelevantPolygons(
            List<RestrictedZone> activeZones,
            double altitudeM, double refLat, double refLon, double cosRef,
            double searchMinX, double searchMaxX, double searchMinY, double searchMaxY) {
        List<EnuPolygon> result = new ArrayList<>();
        for (RestrictedZone zone : activeZones) {
            if (zone == null || zone.rings() == null || zone.rings().isEmpty()) {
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

            List<List<List<Double>>> rings = zone.rings();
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

    private static EnuRing flattenEnuRing(List<List<Double>> ring, double refLat, double refLon, double cosRef) {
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

    public static EnuPoint toEnu(double lat, double lon, double refLat, double refLon, double cosRef) {
        return new EnuPoint((lon - refLon) * 111320.0 * cosRef, (lat - refLat) * 111320.0);
    }

    public static GeoPoint toGeoPoint(double x, double y, double refLat, double refLon, double cosRef) {
        double lat = refLat + (y / 111320.0);
        double lon = refLon + (x / (111320.0 * cosRef));
        return new GeoPoint(Math.round(lat * 1e6) / 1e6, Math.round(lon * 1e6) / 1e6);
    }

    private static int clampIndex(int idx, int size) {
        return Math.max(0, Math.min(size - 1, idx));
    }
}
