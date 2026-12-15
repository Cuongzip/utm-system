package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy.EnvelopeThresholds;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CrossTrackResult;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ReachedWaypointInfo;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SpatialEnvelopeEvaluation;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SpatialEnvelopeInput;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightWaypoint;
import com.utm.starter.math.GeoMath;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ConformanceEnvelopeEvaluator {

    public static final double WAYPOINT_REACHED_THRESHOLD_M = 35.0;
    public static final int WAYPOINT_FORWARD_LOOKAHEAD = 3;
    public static final double TIME_SYNC_MAX_DIFFERENTIAL_SEC = 5.0;
    public static final double AIRBORNE_LIFTOFF_ALT_M = 3.0;
    public static final double TOUCHDOWN_MAX_ALT_AGL_M = 1.5;
    public static final double TOUCHDOWN_MAX_GROUND_SPEED_MPS = 0.5;
    public static final double TOUCHDOWN_MAX_VERT_SPEED_MPS = 0.5;
    public static final double HUB_TOUCHDOWN_RADIUS_M = 100.0;
    public static final long RESTART_TOUCHDOWN_MIN_FLIGHT_AGE_SEC = 20L;

    public record OverrideVerticalResult(double effectiveVerticalErrorM, boolean clearOverride) {
    }

    public record WaypointMatchResult(ReachedWaypointInfo reachedInfo, Integer updatedLastReachedIndex) {
    }

    public String normalizeOperationalStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        String compact = rawStatus.trim().replace("_", "").replace("-", "");
        return switch (compact.toUpperCase(Locale.ROOT)) {
            case "UNDECLARED" -> "UNDECLARED";
            case "GROUND" -> "GROUND";
            case "AIRBORNE" -> "AIRBORNE";
            case "EMERGENCY" -> "EMERGENCY";
            case "REMOTEIDSYSTEMFAILURE" -> "REMOTE_ID_SYSTEM_FAILURE";
            default -> rawStatus.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        };
    }

    public boolean isTakeoffOrLandingPhase(String normalizedOpStatus, String modeUpper) {
        return "GROUND".equals(normalizedOpStatus)
                || "TAKEOFF".equals(modeUpper)
                || "AUTO_TAKEOFF".equals(modeUpper)
                || "LANDING".equals(modeUpper)
                || "AUTO_LAND".equals(modeUpper)
                || "AUTO_PRECLAND".equals(modeUpper)
                || "LANDED".equals(modeUpper)
                || "STANDBY".equals(modeUpper)
                || "AUTO_READY".equals(modeUpper)
                || "EMERGENCY_STOP".equals(modeUpper);
    }

    public boolean isCommandedVerticalPhase(String normalizedOpStatus, String modeUpper) {
        return isTakeoffOrLandingPhase(normalizedOpStatus, modeUpper)
                || "RTL".equals(modeUpper)
                || "AUTO_RTL".equals(modeUpper)
                || "DIVERT".equals(modeUpper)
                || "ALTITUDE_CHANGE".equals(modeUpper);
    }

    public Double computeVerticalSpeedMs(
            Double reportedVerticalSpeed,
            Double effectiveAlt,
            Double prevAlt,
            ZonedDateTime prevTime,
            ZonedDateTime currentTime) {
        if (reportedVerticalSpeed != null) {
            return reportedVerticalSpeed;
        }
        if (effectiveAlt != null && prevAlt != null && prevTime != null && currentTime != null) {
            long dtMs = Duration.between(prevTime, currentTime).toMillis();
            if (dtMs >= 500 && dtMs <= 10000) {
                return (effectiveAlt - prevAlt) / (dtMs / 1000.0);
            }
        }
        return null;
    }

    public boolean isRapidDescent(boolean commandedVerticalPhase, Double verticalSpeedMs) {
        return !commandedVerticalPhase && verticalSpeedMs != null && verticalSpeedMs < -5.0;
    }

    public boolean isAirborneBeyondSchedule(
            FlightStatus status,
            ZonedDateTime scheduledArrival,
            String normalizedOpStatus,
            String modeUpper,
            Double effectiveAlt,
            ZonedDateTime now) {
        if (scheduledArrival == null || now == null || !now.isAfter(scheduledArrival)) {
            return false;
        }
        if (status != FlightStatus.ACTIVE && status != FlightStatus.DIVERTED) {
            return false;
        }
        boolean isGrounded = "GROUND".equals(normalizedOpStatus)
                || "LANDED".equals(modeUpper)
                || "STANDBY".equals(modeUpper)
                || "AUTO_READY".equals(modeUpper)
                || (effectiveAlt != null && effectiveAlt <= 1.0 && !"AIRBORNE".equals(normalizedOpStatus));
        return !isGrounded;
    }

    public void appendRegulatoryViolations(
            List<String> violations,
            boolean ridFailure,
            boolean timeSyncBreached,
            Double rawDriftSec,
            boolean scheduleOverrun) {
        if (ridFailure) {
            violations.add("Remote ID broadcast failure reported (REMOTE_ID_SYSTEM_FAILURE)");
        }
        if (timeSyncBreached && rawDriftSec != null) {
            violations.add(String.format("Telemetry time-sync drift %.2fs exceeds %.1fs limit",
                    rawDriftSec, TIME_SYNC_MAX_DIFFERENTIAL_SEC));
        }
        if (scheduleOverrun) {
            violations.add("Flight airborne past authorized scheduled arrival time");
        }
    }

    public OverrideVerticalResult computeEffectiveVerticalErrorM(
            Double currentAlt,
            boolean takeoffOrLandingPhase,
            double minSafeAltitudeM,
            Double maxAltitudeM,
            double altitudeBufferM,
            CrossTrackResult result,
            AltitudeOverrideState override,
            Instant now) {
        if (currentAlt == null || override == null) {
            return new OverrideVerticalResult(result.verticalErrorM(), false);
        }
        if (override.expiresAt() != null && now.isAfter(override.expiresAt())) {
            return new OverrideVerticalResult(result.verticalErrorM(), true);
        }
        if (override.expiresAt() != null && result.verticalErrorM() <= altitudeBufferM) {
            return new OverrideVerticalResult(result.verticalErrorM(), true);
        }
        if (!takeoffOrLandingPhase && currentAlt < minSafeAltitudeM) {
            return new OverrideVerticalResult(result.verticalErrorM(), false);
        }
        if (maxAltitudeM != null && maxAltitudeM > 0.0 && currentAlt > maxAltitudeM + altitudeBufferM) {
            return new OverrideVerticalResult(result.verticalErrorM(), false);
        }
        double effectiveTargetAlt = override.targetAltitudeM();
        if (!takeoffOrLandingPhase) {
            effectiveTargetAlt = Math.max(minSafeAltitudeM, effectiveTargetAlt);
        }
        if (maxAltitudeM != null && maxAltitudeM > 0.0) {
            effectiveTargetAlt = Math.min(maxAltitudeM, effectiveTargetAlt);
        }
        double lowBand = Math.min(result.expectedAltitudeM(), effectiveTargetAlt);
        double highBand = Math.max(result.expectedAltitudeM(), effectiveTargetAlt);
        if (currentAlt >= lowBand && currentAlt <= highBand) {
            return new OverrideVerticalResult(0.0, false);
        }
        double bandDist = currentAlt < lowBand ? (lowBand - currentAlt) : (currentAlt - highBand);
        return new OverrideVerticalResult(Math.min(result.verticalErrorM(), bandDist), false);
    }

    public SpatialEnvelopeEvaluation evaluateSpatialEnvelope(
            SpatialEnvelopeInput in,
            ConformanceHysteresisPolicy hysteresisPolicy) {
        EnvelopeThresholds t = hysteresisPolicy.computeThresholds(
                in.corridorRadiusM(), in.altitudeBufferM(), in.prevBreach(), in.inContingencyTransition());

        boolean lateralBreached = in.crossTrackDistanceM() > t.lateralLimitM();
        boolean plannedTerminalRamp = !lateralBreached
                && in.expectedAltitudeM() < in.minSafeAltitudeM()
                && in.rawVerticalErrorM() <= 2.0;
        boolean floorBreached = !in.takeoffOrLandingPhase() && !plannedTerminalRamp
                && in.effectiveAlt() < in.minSafeAltitudeM();
        boolean ceilingBreached = in.maxAuthorizedAlt() != null && in.maxAuthorizedAlt() > 0.0
                && in.effectiveAlt() > in.maxAuthorizedAlt() + in.altitudeBufferM();
        boolean verticalBreached = !in.commandedVerticalPhase()
                && in.effectiveVerticalErrorM() > t.verticalLimitM();
        boolean anyVerticalBreach = verticalBreached || floorBreached || ceilingBreached;
        boolean severeVerticalBreach = floorBreached
                || ceilingBreached
                || (!in.commandedVerticalPhase() && in.effectiveVerticalErrorM() > t.verticalContingentThresholdM());

        BreachHysteresisState nextHysteresis = (lateralBreached || verticalBreached)
                ? new BreachHysteresisState(lateralBreached, verticalBreached)
                : null;

        List<String> violations = new ArrayList<>();
        if (lateralBreached) {
            violations.add(String.format("Cross-track deviation %.1fm exceeds corridor radius %.1fm",
                    in.crossTrackDistanceM(), in.corridorRadiusM()));
        }
        if (floorBreached) {
            violations.add(String.format("Altitude %.1fm falls below minimum safe altitude %.1fm",
                    in.effectiveAlt(), in.minSafeAltitudeM()));
        }
        if (ceilingBreached) {
            violations.add(String.format("Altitude %.1fm exceeds maximum authorized ceiling %.1fm",
                    in.effectiveAlt(), in.maxAuthorizedAlt()));
        }
        if (verticalBreached) {
            violations.add(String.format("Vertical deviation %.1fm exceeds altitude buffer %.1fm",
                    in.effectiveVerticalErrorM(), in.altitudeBufferM()));
        }
        appendRegulatoryViolations(violations, in.ridFailure(), in.timeSyncBreached(),
                in.rawDriftSec(), in.scheduleOverrun());

        boolean hasTrajectoryBreach = lateralBreached || anyVerticalBreach;
        if (in.lowBattery() && in.batteryPct() != null) {
            violations.add(String.format("Low battery level: %.1f%%. Return to base recommended", in.batteryPct()));
        }

        ConformanceStatus tentativeStatus;
        if (in.crossTrackDistanceM() > t.lateralContingentThresholdM() || severeVerticalBreach
                || (lateralBreached && anyVerticalBreach)) {
            tentativeStatus = ConformanceStatus.CONTINGENT;
        } else if (hasTrajectoryBreach || in.ridFailure() || in.timeSyncBreached()
                || in.scheduleOverrun() || in.lowBattery()) {
            tentativeStatus = ConformanceStatus.NON_CONFORMING;
        } else {
            tentativeStatus = ConformanceStatus.CONFORMANT;
        }

        boolean criticalFloorBreach = !in.takeoffOrLandingPhase() && !plannedTerminalRamp
                && in.effectiveAlt() < (in.minSafeAltitudeM() - 10.0);
        boolean criticalVerticalBreach = !in.commandedVerticalPhase()
                && in.effectiveVerticalErrorM() > t.verticalEmergencyThresholdM();
        boolean lateralEmergencyBreach = in.crossTrackDistanceM() > t.lateralEmergencyThresholdM();

        String corridorAlertType = (lateralBreached && anyVerticalBreach)
                ? "3D_VOLUME_BREACH"
                : (lateralBreached ? "LATERAL_CORRIDOR_BREACH" : "VERTICAL_ALTITUDE_BREACH");
        String conflictType = hasTrajectoryBreach ? "geofence_violation" : null;
        String alertType = hasTrajectoryBreach ? corridorAlertType : null;

        return new SpatialEnvelopeEvaluation(
                lateralBreached, verticalBreached, floorBreached, ceilingBreached,
                anyVerticalBreach, severeVerticalBreach, criticalFloorBreach, criticalVerticalBreach,
                lateralEmergencyBreach, hasTrajectoryBreach, violations, tentativeStatus,
                nextHysteresis, conflictType, alertType);
    }

    public WaypointMatchResult detectReachedWaypoint(
            List<FlightWaypoint> structuredWaypoints,
            List<List<Double>> routeCoordinates,
            int lastReached,
            double lat,
            double lon) {
        double metersPerDegLon = RouteGeometryCompiler.METERS_PER_DEG_LAT
                * Math.max(1e-6, Math.cos(Math.toRadians(lat)));

        if (structuredWaypoints != null && !structuredWaypoints.isEmpty()) {
            int maxIdx = Math.min(structuredWaypoints.size() - 1, lastReached + WAYPOINT_FORWARD_LOOKAHEAD);
            ReachedWaypointInfo newlyReached = null;
            Integer updatedIdx = null;
            for (int idx = lastReached + 1; idx <= maxIdx; idx++) {
                FlightWaypoint wp = structuredWaypoints.get(idx);
                if (wp == null || wp.latitude() == null || wp.longitude() == null) {
                    continue;
                }
                boolean requiresConfirmation = Boolean.TRUE.equals(wp.waitForConfirmation());
                double dx = (wp.longitude() - lon) * metersPerDegLon;
                double dy = (wp.latitude() - lat) * RouteGeometryCompiler.METERS_PER_DEG_LAT;
                if (Math.hypot(dx, dy) <= WAYPOINT_REACHED_THRESHOLD_M) {
                    updatedIdx = idx;
                    int reportedSeq = wp.sequence() != null ? wp.sequence() : (idx + 1);
                    newlyReached = new ReachedWaypointInfo(reportedSeq, requiresConfirmation);
                    if (requiresConfirmation) {
                        return new WaypointMatchResult(newlyReached, updatedIdx);
                    }
                } else if (requiresConfirmation) {
                    break;
                }
            }
            return new WaypointMatchResult(newlyReached, updatedIdx);
        }

        if (routeCoordinates == null || routeCoordinates.size() < 2) {
            return new WaypointMatchResult(null, null);
        }
        int maxIdx = Math.min(routeCoordinates.size() - 1, lastReached + WAYPOINT_FORWARD_LOOKAHEAD);
        Integer newlyReached = null;
        for (int idx = lastReached + 1; idx <= maxIdx; idx++) {
            List<Double> coord = routeCoordinates.get(idx);
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double dx = (coord.get(0) - lon) * metersPerDegLon;
            double dy = (coord.get(1) - lat) * RouteGeometryCompiler.METERS_PER_DEG_LAT;
            if (Math.hypot(dx, dy) <= WAYPOINT_REACHED_THRESHOLD_M) {
                newlyReached = idx;
            }
        }
        return newlyReached != null
                ? new WaypointMatchResult(new ReachedWaypointInfo(newlyReached, false), newlyReached)
                : new WaypointMatchResult(null, null);
    }

    public boolean isExternalTouchdownSample(
            String normalizedOpStatus,
            String modeUpper,
            Double effectiveAlt,
            Double speedMps,
            Double verticalSpeedMps) {
        if (effectiveAlt == null || effectiveAlt > TOUCHDOWN_MAX_ALT_AGL_M) {
            return false;
        }
        if (speedMps != null && Math.abs(speedMps) > TOUCHDOWN_MAX_GROUND_SPEED_MPS) {
            return false;
        }
        if (verticalSpeedMps != null && Math.abs(verticalSpeedMps) > TOUCHDOWN_MAX_VERT_SPEED_MPS) {
            return false;
        }
        return "GROUND".equals(normalizedOpStatus)
                || "LANDED".equals(modeUpper)
                || "STANDBY".equals(modeUpper)
                || "AUTO_READY".equals(modeUpper)
                || "DISARMED".equals(modeUpper)
                || effectiveAlt <= 0.5;
    }

    public boolean isPostRestartLandedFlight(
            FlightStatus status,
            ZonedDateTime actualDeparture,
            Double telLat,
            Double telLon,
            List<List<Double>> plannedCoords,
            ZonedDateTime now) {
        if (actualDeparture == null || now == null) {
            return false;
        }
        long elapsedSec = Math.max(0L, Duration.between(actualDeparture, now).getSeconds());
        if (elapsedSec < RESTART_TOUCHDOWN_MIN_FLIGHT_AGE_SEC) {
            return false;
        }
        if (status == FlightStatus.DIVERTED) {
            return true;
        }
        if (telLat != null && telLon != null && plannedCoords != null && plannedCoords.size() >= 2) {
            List<Double> firstPt = plannedCoords.getFirst();
            List<Double> lastPt = plannedCoords.getLast();
            if (lastPt != null && lastPt.size() >= 2 && lastPt.get(0) != null && lastPt.get(1) != null) {
                double distToArrival = GeoMath.haversineMeters(telLat, telLon, lastPt.get(1), lastPt.get(0));
                if (distToArrival <= HUB_TOUCHDOWN_RADIUS_M) {
                    if (firstPt == null || firstPt.size() < 2 || firstPt.get(0) == null || firstPt.get(1) == null) {
                        return true;
                    }
                    double distToDep = GeoMath.haversineMeters(telLat, telLon, firstPt.get(1), firstPt.get(0));
                    return distToDep > HUB_TOUCHDOWN_RADIUS_M;
                }
            }
        }
        return false;
    }

    public String selectLandingHubId(
            FlightStatus status,
            String departureHubId,
            String arrivalHubId,
            double distToDep,
            double distToArr) {
        boolean atDep = departureHubId != null && distToDep <= HUB_TOUCHDOWN_RADIUS_M;
        boolean atArr = arrivalHubId != null && distToArr <= HUB_TOUCHDOWN_RADIUS_M;
        if (atDep && atArr) {
            if (status == FlightStatus.DIVERTED) {
                return distToDep <= distToArr ? departureHubId : arrivalHubId;
            }
            return distToArr <= distToDep ? arrivalHubId : departureHubId;
        }
        if (status == FlightStatus.DIVERTED) {
            return atDep ? departureHubId : (atArr ? arrivalHubId : null);
        }
        return atArr ? arrivalHubId : (atDep ? departureHubId : null);
    }
}
