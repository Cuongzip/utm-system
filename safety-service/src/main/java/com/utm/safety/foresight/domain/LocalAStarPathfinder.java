package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.AStarGeometryOps.EnuPoint;
import com.utm.safety.foresight.domain.AStarGridBuilder.SearchWorkspace;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

public final class LocalAStarPathfinder {

    public static final double DEFAULT_CELL_SIZE_M = 75.0;
    public static final double DEFAULT_NFZ_BUFFER_M = 60.0;
    private static final int MAX_POOLED_WORKSPACES = 16;

    private final boolean enabled;
    private final AStarGridBuilder gridBuilder;
    private final AStarSearchKernel searchKernel;
    private final PathSmoother pathSmoother;
    private final ConcurrentLinkedQueue<SearchWorkspace> workspacePool = new ConcurrentLinkedQueue<>();
    private final AtomicInteger poolSize = new AtomicInteger(0);

    public LocalAStarPathfinder(boolean enabled, double cellSizeM, double nfzBufferM) {
        this.enabled = enabled;
        this.gridBuilder = new AStarGridBuilder(cellSizeM, nfzBufferM);
        this.searchKernel = new AStarSearchKernel(nfzBufferM);
        this.pathSmoother = new PathSmoother(nfzBufferM);
    }

    public LocalAStarPathfinder() {
        this(true, DEFAULT_CELL_SIZE_M, DEFAULT_NFZ_BUFFER_M);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public record PathResult(
            List<GeoPoint> waypoints,
            boolean found,
            boolean usedAStar,
            double addedPathKm
    ) {
    }

    public SearchWorkspace prepareWorkspace(
            double startLat, double startLon,
            double goalLat, double goalLon,
            double altitudeM,
            GeoPoint cpaPoint,
            List<RestrictedZone> activeZones) {
        if (!enabled) {
            return null;
        }
        return gridBuilder.prepareWorkspace(
                startLat, startLon, goalLat, goalLon, altitudeM, cpaPoint, activeZones);
    }

    public PathResult findBypassPath(
            double startLat, double startLon,
            double goalLat, double goalLon,
            double altitudeM,
            GeoPoint cpaPoint,
            double cpaRepulsionRadiusM,
            List<RestrictedZone> activeZones) {
        if (!enabled) {
            return new PathResult(List.of(), false, false, 0.0);
        }
        SearchWorkspace pooled = workspacePool.poll();
        if (pooled != null) {
            poolSize.decrementAndGet();
        }
        SearchWorkspace workspace = null;
        try {
            workspace = gridBuilder.prepareWorkspaceInto(
                    pooled, startLat, startLon, goalLat, goalLon, altitudeM, cpaPoint, activeZones);
            return findBypassPath(workspace, cpaRepulsionRadiusM, true);
        } finally {
            SearchWorkspace toReturn = workspace != null ? workspace : pooled;
            if (toReturn != null && poolSize.get() < MAX_POOLED_WORKSPACES) {
                toReturn.relevantPolygons = List.of();
                workspacePool.offer(toReturn);
                poolSize.incrementAndGet();
            }
        }
    }

    public PathResult findBypassPath(
            SearchWorkspace ws,
            double cpaRepulsionRadiusM,
            boolean preferRightTurn) {
        if (ws == null) {
            return new PathResult(List.of(), false, false, 0.0);
        }
        List<EnuPoint> rawGridPoints = searchKernel.searchRawPath(ws, cpaRepulsionRadiusM, preferRightTurn);
        if (rawGridPoints.isEmpty()) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        double repulsionR = ws.cpaEnu != null ? Math.max(0.0, cpaRepulsionRadiusM) : 0.0;
        double cpaHardSmoothRadiusM = ws.cpaEnu != null ? Math.min(420.0, repulsionR * 0.72) : 0.0;

        List<EnuPoint> intermediate = pathSmoother.smoothAndCapIntermediate(
                rawGridPoints, ws.startEnu, ws.goalEnu, 3, ws.relevantPolygons, ws.cpaEnu, cpaHardSmoothRadiusM);
        if (intermediate.isEmpty()) {
            return new PathResult(List.of(), false, false, 0.0);
        }

        List<GeoPoint> wps = new ArrayList<>(intermediate.size());
        for (EnuPoint p : intermediate) {
            wps.add(AStarGridBuilder.toGeoPoint(p.x(), p.y(), ws.refLat, ws.refLon, ws.cosRef));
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
}
