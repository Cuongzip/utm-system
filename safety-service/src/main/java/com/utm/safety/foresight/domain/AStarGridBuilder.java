package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.AStarGeometryOps.EnuPoint;
import com.utm.safety.foresight.domain.AStarGeometryOps.EnuPolygon;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;

import java.util.Arrays;
import java.util.List;

public final class AStarGridBuilder {

    static final int MAX_GRID_DIM = 40;
    private static final double MARGIN_M = 800.0;

    private final double cellSizeM;
    private final AStarZoneCache zoneCache;

    public AStarGridBuilder(double cellSizeM, double nfzBufferM) {
        this.cellSizeM = Math.max(25.0, cellSizeM);
        this.zoneCache = new AStarZoneCache(Math.max(0.0, nfzBufferM));
    }

    public static final class SearchWorkspace {
        double refLat;
        double refLon;
        double cosRef;
        EnuPoint startEnu;
        EnuPoint goalEnu;
        double directDistM;
        double dirUx;
        double dirUy;
        EnuPoint cpaEnu;
        double searchMinX;
        double searchMinY;
        double stepM;
        int cols;
        int rows;
        int startCol;
        int startRow;
        int goalCol;
        int goalRow;
        List<EnuPolygon> relevantPolygons;
        final byte[] cellState;
        final double[] gScore;
        final int[] cameFrom;
        final int[] gEpoch;
        final int[] closedEpoch;
        final AStarSearchKernel.IndexedMinHeap openHeap;
        int searchEpoch;

        SearchWorkspace(int capacity) {
            this.cellState = new byte[capacity];
            this.gScore = new double[capacity];
            this.cameFrom = new int[capacity];
            this.gEpoch = new int[capacity];
            this.closedEpoch = new int[capacity];
            this.openHeap = new AStarSearchKernel.IndexedMinHeap(capacity);
            this.searchEpoch = 0;
        }

        void configure(
                double refLat, double refLon, double cosRef,
                EnuPoint startEnu, EnuPoint goalEnu, double directDistM, EnuPoint cpaEnu,
                double searchMinX, double searchMinY, double stepM,
                int cols, int rows, int startCol, int startRow, int goalCol, int goalRow,
                List<EnuPolygon> relevantPolygons, boolean clearCells) {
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
            if (clearCells) {
                Arrays.fill(this.cellState, 0, cols * rows, (byte) 0);
            }
            if (this.searchEpoch >= Integer.MAX_VALUE - 2) {
                Arrays.fill(this.gEpoch, 0);
                Arrays.fill(this.closedEpoch, 0);
                this.searchEpoch = 0;
            }
        }
    }

    public SearchWorkspace prepareWorkspace(
            double startLat, double startLon,
            double goalLat, double goalLon,
            double altitudeM,
            GeoPoint cpaPoint,
            List<RestrictedZone> activeZones) {
        return prepareWorkspaceInto(null, startLat, startLon, goalLat, goalLon, altitudeM, cpaPoint, activeZones);
    }

    SearchWorkspace prepareWorkspaceInto(
            SearchWorkspace reusable,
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

        List<EnuPolygon> relevantPolygons = zoneCache.extractRelevant(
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

        int total = cols * rows;
        boolean reused = reusable != null && reusable.cellState.length >= total;
        SearchWorkspace ws = reused ? reusable : new SearchWorkspace(total);
        ws.configure(refLat, refLon, cosRef, startEnu, goalEnu, directDistM, cpaEnu,
                searchMinX, searchMinY, stepM, cols, rows, startCol, startRow, goalCol, goalRow,
                relevantPolygons, reused);
        return ws;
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
