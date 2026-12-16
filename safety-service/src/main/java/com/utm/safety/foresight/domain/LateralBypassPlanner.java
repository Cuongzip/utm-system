package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.AStarGridBuilder.SearchWorkspace;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RejoinTarget;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.domain.model.ForesightGeoMath;

import java.util.List;

public final class LateralBypassPlanner {

    @FunctionalInterface
    public interface AirspacePathSafetyChecker {
        boolean isPathSafe(
                double curLat,
                double curLon,
                double altitudeM,
                List<GeoPoint> bypassWaypoints,
                GeoPoint resumePoint);

        default boolean isPathSafe(
                double curLat,
                double curLon,
                double altitudeM,
                List<GeoPoint> bypassWaypoints,
                GeoPoint resumePoint,
                List<RestrictedZone> activeZones) {
            return isPathSafe(curLat, curLon, altitudeM, bypassWaypoints, resumePoint);
        }
    }

    private final LocalAStarPathfinder aStarPathfinder;

    public LateralBypassPlanner(LocalAStarPathfinder aStarPathfinder) {
        this.aStarPathfinder = aStarPathfinder != null ? aStarPathfinder : new LocalAStarPathfinder();
    }

    public LocalAStarPathfinder getPathfinder() {
        return aStarPathfinder;
    }

    public BypassSelection chooseSafeLateralBypass(
            String excludeObjectId,
            double curLat,
            double curLon,
            double altitudeM,
            double curHeading,
            double forwardMeters,
            double lateralMeters,
            GeoPoint cpaPoint,
            List<AgentState> allStates,
            List<GeoPoint> remainingWps,
            boolean preferRightTurn,
            List<RestrictedZone> activeZones,
            RejoinTarget precomputedRejoin,
            SearchWorkspace sharedWorkspace,
            AirspacePathSafetyChecker safetyChecker) {
        AirspacePathSafetyChecker checker = safetyChecker != null
                ? safetyChecker
                : (lat, lon, alt, wps, resume) -> true;
        BypassSelection multiWpAStarFallback = null;
        if (aStarPathfinder.isEnabled() && activeZones != null && !activeZones.isEmpty()) {
            RejoinTarget rejoinTarget = precomputedRejoin != null
                    ? precomputedRejoin
                    : RouteWaypointExtractor.resolveLateralRejoinTarget(
                            curLat, curLon, curHeading, forwardMeters, remainingWps);
            GeoPoint rejoinPoint = rejoinTarget.point();
            boolean replaceFirstWaypoint = rejoinTarget.replaceFirstWaypoint();

            SearchWorkspace ws = sharedWorkspace != null
                    ? sharedWorkspace
                    : aStarPathfinder.prepareWorkspace(
                            curLat, curLon, rejoinPoint.lat(), rejoinPoint.lon(),
                            altitudeM, cpaPoint, activeZones);
            LocalAStarPathfinder.PathResult astarRes = aStarPathfinder.findBypassPath(
                    ws, Math.max(300.0, lateralMeters), preferRightTurn);
            if (astarRes.found() && !astarRes.waypoints().isEmpty()) {
                List<GeoPoint> astarWps = astarRes.waypoints();
                if (astarWps.size() == 1) {
                    if (checker.isPathSafe(curLat, curLon, altitudeM, astarWps, rejoinPoint, activeZones)) {
                        return new BypassSelection(
                                astarWps.getFirst(), astarWps, true, true, astarRes.addedPathKm(), replaceFirstWaypoint);
                    }
                } else {
                    for (GeoPoint wp : astarWps) {
                        if (checker.isPathSafe(curLat, curLon, altitudeM, List.of(wp), rejoinPoint, activeZones)) {
                            return new BypassSelection(
                                    wp, List.of(wp), true, true, astarRes.addedPathKm(), replaceFirstWaypoint);
                        }
                    }
                    if (checker.isPathSafe(curLat, curLon, altitudeM, astarWps, rejoinPoint, activeZones)) {
                        multiWpAStarFallback = new BypassSelection(
                                astarWps.getFirst(), astarWps, true, true, astarRes.addedPathKm(), replaceFirstWaypoint);
                    }
                }
            }
        }

        double apexForwardM = forwardMeters;
        if (cpaPoint != null) {
            double distToCpa = ForesightGeoMath.haversineMeters(curLat, curLon, cpaPoint.lat(), cpaPoint.lon());
            if (distToCpa >= 150.0) {
                apexForwardM = Math.max(350.0, Math.min(forwardMeters, Math.min(1200.0, distToCpa + 250.0)));
            }
        }
        GeoPoint ahead = ForesightGeoMath.moveAlongBearing(curLat, curLon, curHeading, apexForwardM);
        GeoPoint rightPt = ForesightGeoMath.moveAlongBearing(
                ahead.lat(), ahead.lon(), (curHeading + 90.0) % 360.0, lateralMeters);
        GeoPoint leftPt = ForesightGeoMath.moveAlongBearing(
                ahead.lat(), ahead.lon(), (curHeading + 270.0) % 360.0, lateralMeters);

        GeoPoint resumePoint = (remainingWps != null && !remainingWps.isEmpty())
                ? (remainingWps.size() >= 2 ? remainingWps.get(1) : remainingWps.getFirst())
                : null;
        boolean rightSafe = checker.isPathSafe(curLat, curLon, altitudeM, List.of(rightPt), resumePoint, activeZones);
        boolean leftSafe = checker.isPathSafe(curLat, curLon, altitudeM, List.of(leftPt), resumePoint, activeZones);
        if (!rightSafe && !leftSafe && multiWpAStarFallback != null) {
            return multiWpAStarFallback;
        }
        double rightClearance = ForesightGeoMath.minClearanceAgainstStates(
                excludeObjectId, rightPt.lat(), rightPt.lon(), allStates);
        double leftClearance = ForesightGeoMath.minClearanceAgainstStates(
                excludeObjectId, leftPt.lat(), leftPt.lon(), allStates);

        boolean chooseRight;
        if (rightSafe != leftSafe) {
            chooseRight = rightSafe;
        } else if (preferRightTurn && rightSafe && rightClearance >= 150.0) {
            chooseRight = true;
        } else {
            chooseRight = rightClearance >= leftClearance;
        }
        GeoPoint chosen = chooseRight ? rightPt : leftPt;
        boolean chosenSafe = chooseRight ? rightSafe : leftSafe;
        GeoPoint rounded = new GeoPoint(
                Math.round(chosen.lat() * 1e6) / 1e6,
                Math.round(chosen.lon() * 1e6) / 1e6);
        return new BypassSelection(
                rounded, List.of(rounded), chosenSafe, false, 0.0,
                remainingWps != null && remainingWps.size() >= 2);
    }
}
