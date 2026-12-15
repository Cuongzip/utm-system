package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.InitialRouteVector;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.RejoinTarget;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.SegmentProjection;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;

import java.util.ArrayList;
import java.util.List;

public final class RouteWaypointExtractor {

    private RouteWaypointExtractor() {
    }

    public static boolean isTerminalLandingMode(String normalizedFlightMode) {
        return "LANDING".equals(normalizedFlightMode) || "EMERGENCY_STOP".equals(normalizedFlightMode);
    }

    public static boolean isContingencyFlight(String flightStatus, String normalizedFlightMode) {
        if ("diverted".equalsIgnoreCase(flightStatus)) {
            return true;
        }
        return "RTL".equals(normalizedFlightMode)
                || "DIVERT".equals(normalizedFlightMode)
                || "EMERGENCY".equals(normalizedFlightMode)
                || isTerminalLandingMode(normalizedFlightMode);
    }

    public static InitialRouteVector extractInitialRouteVector(List<List<Double>> plannedCoords) {
        if (plannedCoords == null || plannedCoords.isEmpty()) {
            return null;
        }
        List<Double> first = plannedCoords.getFirst();
        if (first == null || first.size() < 2 || first.get(0) == null || first.get(1) == null) {
            return null;
        }
        double startLon = first.get(0);
        double startLat = first.get(1);
        for (int i = 1; i < plannedCoords.size(); i++) {
            List<Double> c = plannedCoords.get(i);
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                if (ForesightGeoMath.haversineMeters(startLat, startLon, c.get(1), c.get(0)) > 15.0) {
                    return new InitialRouteVector(
                            startLat, startLon,
                            ForesightGeoMath.bearingDeg(startLat, startLon, c.get(1), c.get(0)));
                }
            }
        }
        return new InitialRouteVector(startLat, startLon, 0.0);
    }

    public static List<GeoPoint> extractRemainingWaypoints(
            List<List<Double>> plannedCoords,
            List<List<Double>> contingencyCoords,
            double curLat,
            double curLon,
            Double curHeadingDeg,
            boolean contingencyFlight,
            String normalizedFlightMode,
            boolean terminalLanding) {
        if (terminalLanding) {
            return List.of();
        }
        if (contingencyFlight) {
            if (contingencyCoords != null && contingencyCoords.size() >= 2) {
                return extractWaypointsFromRoute(contingencyCoords, curLat, curLon, curHeadingDeg, false);
            }
            if ("RTL".equals(normalizedFlightMode) && plannedCoords != null && !plannedCoords.isEmpty()) {
                List<Double> home = plannedCoords.getFirst();
                if (home != null && home.size() >= 2 && home.get(0) != null && home.get(1) != null) {
                    double homeLat = home.get(1);
                    double homeLon = home.get(0);
                    if (ForesightGeoMath.haversineMeters(curLat, curLon, homeLat, homeLon) > 30.0
                            && (curHeadingDeg == null || ForesightGeoMath.angularDiffDeg(
                                    curHeadingDeg, ForesightGeoMath.bearingDeg(curLat, curLon, homeLat, homeLon)) <= 75.0)) {
                        return List.of(new GeoPoint(homeLat, homeLon));
                    }
                }
            }
            return List.of();
        }
        return extractWaypointsFromRoute(plannedCoords, curLat, curLon, curHeadingDeg, true);
    }

    public static List<GeoPoint> extractWaypointsFromRoute(
            List<List<Double>> coords,
            double curLat,
            double curLon,
            Double curHeadingDeg,
            boolean rejectOppositeHeading) {
        if (coords == null || coords.isEmpty()) {
            return List.of();
        }
        List<GeoPoint> vertices = new ArrayList<>();
        for (List<Double> coord : coords) {
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double lon = coord.get(0);
            double lat = coord.get(1);
            if (!vertices.isEmpty()) {
                GeoPoint prev = vertices.getLast();
                if (ForesightGeoMath.haversineMeters(prev.lat(), prev.lon(), lat, lon) < 15.0) {
                    continue;
                }
            }
            vertices.add(new GeoPoint(lat, lon));
        }
        if (vertices.size() < 2) {
            return List.of();
        }

        int bestSeg = 0;
        double bestScore = Double.MAX_VALUE;
        SegmentProjection bestProj = new SegmentProjection(Double.MAX_VALUE, 0.0);
        for (int i = 0; i < vertices.size() - 1; i++) {
            GeoPoint a = vertices.get(i);
            GeoPoint b = vertices.get(i + 1);
            SegmentProjection proj = ForesightGeoMath.projectOntoSegment(curLat, curLon, a, b);
            double score = proj.distanceM();
            if (curHeadingDeg != null) {
                double segBearing = ForesightGeoMath.bearingDeg(a.lat(), a.lon(), b.lat(), b.lon());
                double hdgDiff = ForesightGeoMath.angularDiffDeg(curHeadingDeg, segBearing);
                if (hdgDiff > 75.0) {
                    score += 120.0 + (hdgDiff - 75.0) * 1.5;
                }
            }
            if (score < bestScore) {
                bestScore = score;
                bestSeg = i;
                bestProj = proj;
            }
        }

        int matchedSeg = bestSeg;
        if (bestSeg < vertices.size() - 2) {
            GeoPoint segEnd = vertices.get(bestSeg + 1);
            if (bestProj.t() >= 0.92
                    || ForesightGeoMath.haversineMeters(curLat, curLon, segEnd.lat(), segEnd.lon()) <= 35.0) {
                bestSeg++;
            }
        }

        List<GeoPoint> remaining = new ArrayList<>(vertices.subList(bestSeg + 1, vertices.size()));
        while (remaining.size() > 1) {
            GeoPoint nextWp = remaining.getFirst();
            if (ForesightGeoMath.haversineMeters(curLat, curLon, nextWp.lat(), nextWp.lon()) <= 30.0) {
                remaining.removeFirst();
                continue;
            }
            if (curHeadingDeg != null) {
                double toNextBearing = ForesightGeoMath.bearingDeg(curLat, curLon, nextWp.lat(), nextWp.lon());
                double toAfterBearing = ForesightGeoMath.bearingDeg(
                        curLat, curLon, remaining.get(1).lat(), remaining.get(1).lon());
                if (ForesightGeoMath.angularDiffDeg(curHeadingDeg, toNextBearing) > 105.0
                        && ForesightGeoMath.angularDiffDeg(curHeadingDeg, toAfterBearing) < 75.0) {
                    remaining.removeFirst();
                    continue;
                }
            }
            break;
        }
        if (rejectOppositeHeading && curHeadingDeg != null && !remaining.isEmpty()) {
            GeoPoint segA = vertices.get(matchedSeg);
            GeoPoint segB = vertices.get(matchedSeg + 1);
            double segBearing = ForesightGeoMath.bearingDeg(segA.lat(), segA.lon(), segB.lat(), segB.lon());
            double toNextBearing = ForesightGeoMath.bearingDeg(
                    curLat, curLon, remaining.getFirst().lat(), remaining.getFirst().lon());
            if (ForesightGeoMath.angularDiffDeg(curHeadingDeg, segBearing) > 105.0
                    && ForesightGeoMath.angularDiffDeg(curHeadingDeg, toNextBearing) > 105.0) {
                return List.of();
            }
        }
        return List.copyOf(remaining);
    }

    public static RejoinTarget resolveLateralRejoinTarget(
            double curLat, double curLon, double curHeading, double forwardMeters, List<GeoPoint> remainingWps) {
        if (remainingWps != null && remainingWps.size() >= 2) {
            double firstDistM = ForesightGeoMath.haversineMeters(
                    curLat, curLon, remainingWps.getFirst().lat(), remainingWps.getFirst().lon());
            if (firstDistM <= 2500.0) {
                return new RejoinTarget(remainingWps.get(1), true);
            }
            return new RejoinTarget(remainingWps.getFirst(), false);
        }
        if (remainingWps != null && remainingWps.size() == 1
                && ForesightGeoMath.haversineMeters(
                        curLat, curLon, remainingWps.getFirst().lat(), remainingWps.getFirst().lon()) <= 3000.0) {
            return new RejoinTarget(remainingWps.getFirst(), false);
        }
        GeoPoint synthetic = ForesightGeoMath.moveAlongBearing(
                curLat, curLon, curHeading, Math.min(2500.0, Math.max(900.0, forwardMeters * 1.5)));
        return new RejoinTarget(synthetic, false);
    }

    public static List<GeoPoint> insertLateralBypassWaypoints(
            List<GeoPoint> waypoints,
            List<GeoPoint> bypassWaypoints,
            double baseHeadingDeg,
            boolean replaceFirstWaypoint) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return waypoints != null ? waypoints : List.of();
        }
        List<GeoPoint> updated = new ArrayList<>(bypassWaypoints);
        if (waypoints != null && !waypoints.isEmpty()) {
            if (replaceFirstWaypoint && waypoints.size() >= 2) {
                updated.addAll(waypoints.subList(1, waypoints.size()));
            } else {
                updated.addAll(waypoints);
            }
        } else {
            GeoPoint last = bypassWaypoints.getLast();
            updated.add(ForesightGeoMath.moveAlongBearing(last.lat(), last.lon(), baseHeadingDeg, 6000.0));
        }
        return List.copyOf(updated);
    }
}
