package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;

import java.util.List;

public final class ForesightOverrideApplicator {

    private ForesightOverrideApplicator() {
    }

    public record AppliedOverrideState(
            double alt,
            double heading,
            double speed,
            double vertSpeed,
            double cruiseAlt,
            Double returnCruiseAlt,
            Long maneuverStartedAtMs,
            int remainingHoldSec,
            int remainingSpeedSec,
            double resumeHeading,
            double resumeSpeed,
            List<GeoPoint> remainingWaypoints,
            boolean evictStaleAltitudeOverride
    ) {
    }

    public static AppliedOverrideState applyLiveOverride(
            ActiveManeuverOverride ov,
            double lat,
            double lon,
            double alt,
            double heading,
            double speed,
            double vertSpeed,
            double liveVertSpeed,
            double cruiseAlt,
            double plannedCruiseAlt,
            Double returnCruiseAlt,
            Long maneuverStartedAtMs,
            double defaultSpeed,
            List<GeoPoint> remainingWaypoints,
            long nowMs) {
        int remainingHoldSec = 0;
        int remainingSpeedSec = 0;
        double resumeHeading = heading;
        double resumeSpeed = speed > 0.5 ? speed : defaultSpeed;
        boolean evictStale = false;

        if (ov != null) {
            if ("altitude".equals(ov.kind()) && !ov.armed() && ov.targetAltitudeM() != null) {
                double delta = ov.targetAltitudeM() - alt;
                boolean pastInitWindow = ov.startedAtMs() != null && (nowMs - ov.startedAtMs()) >= 25_000L;
                boolean movingAway = pastInitWindow && Math.abs(delta) > 8.0
                        && Math.abs(liveVertSpeed) >= 0.5 && (liveVertSpeed * delta < 0.0);
                boolean returnedToCruise = pastInitWindow && Math.abs(alt - plannedCruiseAlt) <= 3.0
                        && Math.abs(ov.targetAltitudeM() - plannedCruiseAlt) >= 20.0 && Math.abs(liveVertSpeed) < 0.5;
                if (movingAway || returnedToCruise) {
                    evictStale = true;
                    cruiseAlt = plannedCruiseAlt;
                    returnCruiseAlt = null;
                    maneuverStartedAtMs = null;
                } else if (Math.abs(delta) > 1.0) {
                    vertSpeed = delta > 0.0
                            ? ForesightConstants.ALTITUDE_TACTICAL_CLIMB_RATE_MPS
                            : -ForesightConstants.ALTITUDE_TACTICAL_DESCENT_RATE_MPS;
                } else {
                    alt = ov.targetAltitudeM();
                    vertSpeed = 0.0;
                }
            } else if ("speed".equals(ov.kind()) && ov.overrideSpeedMps() != null) {
                speed = ov.overrideSpeedMps();
                resumeSpeed = ov.returnCruiseSpeedMps() != null ? ov.returnCruiseSpeedMps() : defaultSpeed;
                long elapsedSec = ov.startedAtMs() != null ? Math.max(0L, (nowMs - ov.startedAtMs()) / 1000L) : 0L;
                remainingSpeedSec = (int) Math.max(15L, 90L - elapsedSec);
            } else if ("hold".equals(ov.kind()) && ov.holdUntilMs() != null && ov.holdUntilMs() > nowMs) {
                remainingHoldSec = (int) Math.ceil((ov.holdUntilMs() - nowMs) / 1000.0);
                speed = 0.0;
                vertSpeed = 0.0;
                if (ov.overrideHeadingDeg() != null) resumeHeading = ov.overrideHeadingDeg();
                if (ov.overrideSpeedMps() != null) resumeSpeed = ov.overrideSpeedMps();
            } else if ("lateral".equals(ov.kind())) {
                List<GeoPoint> ovWps = ov.bypassWaypoints() != null && !ov.bypassWaypoints().isEmpty()
                        ? ov.bypassWaypoints()
                        : (ov.bypassTarget() != null ? List.of(ov.bypassTarget()) : List.of());
                if (!ovWps.isEmpty() && ForesightGeoMath.haversineMeters(
                        lat, lon, ovWps.getFirst().lat(), ovWps.getFirst().lon()) > 25.0) {
                    boolean dropFirst = remainingWaypoints.size() >= 2 && ForesightGeoMath.haversineMeters(
                            lat, lon, remainingWaypoints.getFirst().lat(), remainingWaypoints.getFirst().lon()) <= 2500.0;
                    remainingWaypoints = RouteWaypointExtractor.insertLateralBypassWaypoints(
                            remainingWaypoints, ovWps, heading, dropFirst);
                    heading = ForesightGeoMath.bearingDeg(lat, lon, ovWps.getFirst().lat(), ovWps.getFirst().lon());
                } else if (ov.overrideHeadingDeg() != null) {
                    heading = ov.overrideHeadingDeg();
                }
                if (speed < 2.0 && ov.overrideSpeedMps() != null) speed = ov.overrideSpeedMps();
            }
        }

        return new AppliedOverrideState(
                alt, heading, speed, vertSpeed, cruiseAlt, returnCruiseAlt, maneuverStartedAtMs,
                remainingHoldSec, remainingSpeedSec, resumeHeading, resumeSpeed, remainingWaypoints, evictStale);
    }
}
