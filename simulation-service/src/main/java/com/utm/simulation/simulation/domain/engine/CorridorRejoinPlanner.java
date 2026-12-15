package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CorridorRejoinPlanner {

    private final TrajectoryRoutePlanner routePlanner;

    public CorridorRejoinPlanner(TrajectoryRoutePlanner routePlanner) {
        this.routePlanner = routePlanner;
    }

    public void rejoinOriginalRoute(SimulationSessionRuntime runtime) {
        if (runtime.originalWaypoints == null || runtime.originalWaypoints.size() < 2) {
            return;
        }
        int bestSegIdx = -1;
        double bestCrossDist = Double.MAX_VALUE;
        double bestProjLat = runtime.currentLat;
        double bestProjLon = runtime.currentLon;
        double bestProjAlt = runtime.defaultCruiseAlt;

        double cosLat = Math.max(1e-6, Math.cos(Math.toRadians(runtime.currentLat)));
        double lonScale = 111320.0 * cosLat;
        for (int i = 0; i < runtime.originalWaypoints.size() - 1; i++) {
            SimulationWaypoint a = runtime.originalWaypoints.get(i);
            SimulationWaypoint b = runtime.originalWaypoints.get(i + 1);
            double ax = (a.lon() - runtime.currentLon) * lonScale;
            double ay = (a.lat() - runtime.currentLat) * 111320.0;
            double bx = (b.lon() - runtime.currentLon) * lonScale;
            double by = (b.lat() - runtime.currentLat) * 111320.0;
            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;
            if (lenSq <= 4.0) {
                continue;
            }
            double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));
            double crossDist = Math.hypot(ax + t * dx, ay + t * dy);
            double qLat = a.lat() + t * (b.lat() - a.lat());
            double qLon = a.lon() + t * (b.lon() - a.lon());
            double startAirAlt = a.alt() > 2.0 ? a.alt() : (b.alt() > 2.0 ? b.alt() : runtime.defaultCruiseAlt);
            double endAirAlt = b.alt() > 2.0 ? b.alt() : startAirAlt;
            double qAlt = startAirAlt + t * (endAirAlt - startAirAlt);

            if (crossDist + 1.0 < bestCrossDist
                    || (Math.abs(crossDist - bestCrossDist) <= 1.0 && i > bestSegIdx)) {
                bestCrossDist = crossDist;
                bestSegIdx = i;
                bestProjLat = qLat;
                bestProjLon = qLon;
                bestProjAlt = qAlt;
            }
        }

        if (bestSegIdx < 0) {
            bestSegIdx = runtime.originalWaypoints.size() - 2;
            SimulationWaypoint target = runtime.originalWaypoints.get(bestSegIdx + 1);
            bestProjLat = target.lat();
            bestProjLon = target.lon();
            bestProjAlt = target.alt() > 2.0 ? target.alt() : runtime.defaultCruiseAlt;
            bestCrossDist = GeoMath.haversineMeters(runtime.currentLat, runtime.currentLon, bestProjLat, bestProjLon);
        }

        SimulationWaypoint segEnd = runtime.originalWaypoints.get(bestSegIdx + 1);
        double distProjToSegEnd = GeoMath.haversineMeters(bestProjLat, bestProjLon, segEnd.lat(), segEnd.lon());

        List<SimulationWaypoint> rejoined = new ArrayList<>();
        rejoined.add(new SimulationWaypoint(runtime.currentLat, runtime.currentLon, runtime.currentAlt));
        if ((bestCrossDist > 3.0 || Math.abs(runtime.currentAlt - bestProjAlt) > 2.0) && distProjToSegEnd > 15.0) {
            double interceptSpeed = bestCrossDist <= 3.0
                    ? (bestProjAlt >= runtime.currentAlt
                            ? UavKinematicsEngine.MAX_CONTROLLED_CLIMB_MPS
                            : UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS)
                    : runtime.cruiseSpeed;
            rejoined.add(new SimulationWaypoint(bestProjLat, bestProjLon, bestProjAlt, interceptSpeed, 0, null));
        }
        for (int i = bestSegIdx + 1; i < runtime.originalWaypoints.size(); i++) {
            rejoined.add(runtime.originalWaypoints.get(i));
        }
        routePlanner.reroutePath(runtime, rejoined);
    }

    public void updateRemainingAirborneWaypointsAltitude(SimulationSessionRuntime runtime, double clampedAlt) {
        double oldSegLen = (runtime.currentSegment < runtime.cachedSegments.length)
                ? runtime.cachedSegments[runtime.currentSegment].len3dM()
                : 0.0;
        double progressFraction = oldSegLen > 0.001
                ? Math.min(1.0, runtime.distanceInSegment / oldSegLen)
                : 0.0;
        int n = runtime.waypoints.size();
        boolean hasTwoPhaseArr = n >= 4
                && runtime.waypoints.get(n - 1).alt() <= 1.0
                && Math.abs(runtime.waypoints.get(n - 2).alt() - UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M) <= 0.5
                && runtime.waypoints.get(n - 3).alt() > UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M + 0.5
                && runtime.cachedSegments[n - 2].horizM() <= 2.0;
        for (int i = Math.max(0, runtime.currentSegment); i < n; i++) {
            SimulationWaypoint wp = runtime.waypoints.get(i);
            if (wp != null && wp.alt() > 1.0) {
                double nextAlt = (hasTwoPhaseArr && i == n - 2)
                        ? Math.min(UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M, clampedAlt)
                        : clampedAlt;
                runtime.waypoints.set(i, new SimulationWaypoint(
                        wp.lat(), wp.lon(), nextAlt, wp.speed(), wp.hoverDurationSec(), wp.headingAtWaypoint()));
            }
        }
        UavKinematicsEngine.rebuildSegments(runtime);
        if (runtime.currentSegment < runtime.cachedSegments.length) {
            runtime.distanceInSegment = progressFraction * runtime.cachedSegments[runtime.currentSegment].len3dM();
        }
    }

    public void restoreOriginalWaypointsAltitude(SimulationSessionRuntime runtime) {
        if (runtime.originalWaypoints == null || runtime.originalWaypoints.isEmpty()) {
            return;
        }
        double oldSegLen = (runtime.currentSegment < runtime.cachedSegments.length)
                ? runtime.cachedSegments[runtime.currentSegment].len3dM()
                : 0.0;
        double progressFraction = oldSegLen > 0.001
                ? Math.min(1.0, runtime.distanceInSegment / oldSegLen)
                : 0.0;

        boolean indexAligned = runtime.waypoints.size() == runtime.originalWaypoints.size();
        Map<Long, List<SimulationWaypoint>> spatialGrid = null;
        double lonScale = 111320.0 / runtime.getInvCosLat();

        for (int i = Math.max(0, runtime.currentSegment); i < runtime.waypoints.size(); i++) {
            SimulationWaypoint wp = runtime.waypoints.get(i);
            if (wp != null && wp.alt() > 1.0) {
                double targetOrigAlt;
                if (indexAligned
                        && Math.abs(wp.lat() - runtime.originalWaypoints.get(i).lat()) < 1e-5
                        && Math.abs(wp.lon() - runtime.originalWaypoints.get(i).lon()) < 1e-5
                        && runtime.originalWaypoints.get(i).alt() > 2.0) {
                    targetOrigAlt = runtime.originalWaypoints.get(i).alt();
                } else {
                    if (spatialGrid == null) {
                        spatialGrid = buildOriginalWaypointGrid(runtime.originalWaypoints);
                    }
                    targetOrigAlt = resolveOriginalAltitudeFromGrid(
                            wp.lat(), wp.lon(), spatialGrid, lonScale, runtime.originalWaypoints, runtime.defaultCruiseAlt);
                }
                if (Math.abs(wp.alt() - targetOrigAlt) > 0.5) {
                    runtime.waypoints.set(i, new SimulationWaypoint(
                            wp.lat(), wp.lon(), targetOrigAlt, wp.speed(), wp.hoverDurationSec(), wp.headingAtWaypoint()));
                }
            }
        }
        UavKinematicsEngine.rebuildSegments(runtime);
        if (runtime.currentSegment < runtime.cachedSegments.length) {
            runtime.distanceInSegment = progressFraction * runtime.cachedSegments[runtime.currentSegment].len3dM();
        }
        double plannedAlt = resolveCurrentSegmentPlannedAltitude(runtime, progressFraction);
        if (Math.abs(runtime.currentAlt - plannedAlt) > 0.5) {
            runtime.targetAltitudeOverride = plannedAlt;
        }
    }

    private Map<Long, List<SimulationWaypoint>> buildOriginalWaypointGrid(List<SimulationWaypoint> originalWaypoints) {
        Map<Long, List<SimulationWaypoint>> grid = new HashMap<>(originalWaypoints.size() * 2);
        for (SimulationWaypoint orig : originalWaypoints) {
            if (orig != null && orig.alt() > 2.0) {
                long key = packGridCell(Math.round(orig.lat() * 1000.0), Math.round(orig.lon() * 1000.0));
                grid.computeIfAbsent(key, k -> new ArrayList<>(2)).add(orig);
            }
        }
        return grid;
    }

    private static long packGridCell(long latCell, long lonCell) {
        return (latCell << 32) ^ (lonCell & 0xFFFFFFFFL);
    }

    private double resolveOriginalAltitudeFromGrid(
            double lat, double lon, Map<Long, List<SimulationWaypoint>> grid,
            double lonScale, List<SimulationWaypoint> originalWaypoints, double defaultCruiseAlt) {
        long cLat = Math.round(lat * 1000.0);
        long cLon = Math.round(lon * 1000.0);
        double bestDistSq = Double.MAX_VALUE;
        double bestAlt = defaultCruiseAlt;
        for (long dLat = -1; dLat <= 1; dLat++) {
            for (long dLon = -1; dLon <= 1; dLon++) {
                List<SimulationWaypoint> bucket = grid.get(packGridCell(cLat + dLat, cLon + dLon));
                if (bucket == null) {
                    continue;
                }
                for (SimulationWaypoint orig : bucket) {
                    double dx = (orig.lon() - lon) * lonScale;
                    double dy = (orig.lat() - lat) * 111320.0;
                    double dSq = dx * dx + dy * dy;
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        bestAlt = orig.alt();
                    }
                }
            }
        }
        if (bestDistSq < Double.MAX_VALUE) {
            return bestAlt;
        }
        for (SimulationWaypoint orig : originalWaypoints) {
            if (orig != null && orig.alt() > 2.0) {
                double dx = (orig.lon() - lon) * lonScale;
                double dy = (orig.lat() - lat) * 111320.0;
                double dSq = dx * dx + dy * dy;
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestAlt = orig.alt();
                }
            }
        }
        return bestAlt;
    }

    private double resolveCurrentSegmentPlannedAltitude(SimulationSessionRuntime runtime, double progressFraction) {
        if (runtime.currentSegment + 1 < runtime.waypoints.size()) {
            SimulationWaypoint p1 = runtime.waypoints.get(runtime.currentSegment);
            SimulationWaypoint p2 = runtime.waypoints.get(runtime.currentSegment + 1);
            if (p1.alt() > 2.0 && p2.alt() > 2.0) {
                return p1.alt() + progressFraction * (p2.alt() - p1.alt());
            }
            if (p1.alt() > 2.0) {
                return p1.alt();
            }
            if (p2.alt() > 2.0) {
                return p2.alt();
            }
        }
        return runtime.defaultCruiseAlt;
    }
}
