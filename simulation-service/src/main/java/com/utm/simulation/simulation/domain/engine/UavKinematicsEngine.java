package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.CachedSegment;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.domain.model.TelemetryFrame;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.GeoMath;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public final class UavKinematicsEngine {

    public static final double RAD_TO_DEG = 180.0 / Math.PI;
    public static final double MAX_CONTROLLED_CLIMB_MPS = 4.0;
    public static final double MAX_CONTROLLED_DESCENT_MPS = 3.5;
    public static final double MAX_YAW_RATE_DEG_PER_SEC = 45.0;
    public static final double GRAVITY_MPS2 = 9.80665;
    public static final double BATTERY_CAPACITY_WH = 500.0;
    public static final double MOTOR_FAILURE_DRAG_K = 0.22314355;
    public static final double TAKEOFF_SAFE_CLEARANCE_M = 20.0;
    public static final double SLANT_CLIMB_GRADIENT = 0.30;
    public static final double MIN_SLANT_LEG_DISTANCE_M = 80.0;

    public double calculateTotalDistance(List<SimulationWaypoint> waypoints) {
        if (waypoints == null || waypoints.size() < 2) {
            return 0.0;
        }
        double total = 0.0;
        for (int i = 0; i < waypoints.size() - 1; i++) {
            total += GeoMath.haversineMeters(
                    waypoints.get(i).lat(), waypoints.get(i).lon(),
                    waypoints.get(i + 1).lat(), waypoints.get(i + 1).lon());
        }
        return total;
    }

    public double resolveFirstAirborneAltitude(List<SimulationWaypoint> waypoints, double fallbackAlt) {
        if (waypoints != null) {
            for (SimulationWaypoint wp : waypoints) {
                if (wp != null && wp.alt() >= 10.0) {
                    return wp.alt();
                }
            }
        }
        return fallbackAlt;
    }

    public List<SimulationWaypoint> ensureGroundTakeoffWaypoints(
            List<SimulationWaypoint> waypoints,
            double startLat,
            double startLon,
            double defaultCruiseAlt) {
        double targetClimbAlt = Math.max(resolveFirstAirborneAltitude(waypoints, defaultCruiseAlt), 20.0);
        if (waypoints.size() >= 2) {
            SimulationWaypoint wp0 = waypoints.get(0);
            SimulationWaypoint wp1 = waypoints.get(1);
            double horiz01 = GeoMath.haversineMeters(wp0.lat(), wp0.lon(), wp1.lat(), wp1.lon());
            if (horiz01 <= 2.0 && wp1.alt() >= 10.0) {
                List<SimulationWaypoint> normalized = new ArrayList<>(waypoints);
                normalized.set(0, new SimulationWaypoint(
                        wp0.lat(), wp0.lon(), 0.0,
                        wp0.speed() != null && wp0.speed() > 0.0 ? wp0.speed() : 4.0,
                        wp0.hoverDurationSec(), wp0.headingAtWaypoint()));
                normalized.set(1, new SimulationWaypoint(
                        wp1.lat(), wp1.lon(), wp1.alt(),
                        wp1.speed() != null && wp1.speed() > 0.0 ? wp1.speed() : 4.0,
                        wp1.hoverDurationSec(), wp1.headingAtWaypoint()));
                return normalized;
            }
        }

        List<SimulationWaypoint> result = new ArrayList<>();
        double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, targetClimbAlt);
        result.add(new SimulationWaypoint(startLat, startLon, 0.0, 4.0, 0, null));
        result.add(new SimulationWaypoint(startLat, startLon, hSafe, 4.0, 0, null));

        int firstAirborneIdx = -1;
        for (int i = 0; i < waypoints.size(); i++) {
            SimulationWaypoint wp = waypoints.get(i);
            if (GeoMath.haversineMeters(startLat, startLon, wp.lat(), wp.lon()) > 2.0) {
                firstAirborneIdx = i;
                break;
            }
        }

        if (firstAirborneIdx >= 0 && targetClimbAlt > hSafe + 0.5) {
            SimulationWaypoint nextWp = waypoints.get(firstAirborneIdx);
            double dist = GeoMath.haversineMeters(startLat, startLon, nextWp.lat(), nextWp.lon());
            if (dist >= MIN_SLANT_LEG_DISTANCE_M) {
                double tocDist = Math.min((targetClimbAlt - hSafe) / SLANT_CLIMB_GRADIENT, dist * 0.38);
                double frac = tocDist / dist;
                double tocLat = startLat + frac * (nextWp.lat() - startLat);
                double tocLon = startLon + frac * (nextWp.lon() - startLon);
                result.add(new SimulationWaypoint(tocLat, tocLon, targetClimbAlt, null, 0, null));
            } else {
                result.add(new SimulationWaypoint(startLat, startLon, targetClimbAlt, 4.0, 0, null));
            }
        } else if (targetClimbAlt > hSafe + 0.5) {
            result.add(new SimulationWaypoint(startLat, startLon, targetClimbAlt, 4.0, 0, null));
        }

        for (int i = 0; i < waypoints.size(); i++) {
            SimulationWaypoint wp = waypoints.get(i);
            if (i == 0 && GeoMath.haversineMeters(startLat, startLon, wp.lat(), wp.lon()) <= 2.0) {
                continue;
            }
            result.add(wp);
        }
        return result;
    }

    public double resolveInitialHeading(List<SimulationWaypoint> waypoints) {
        if (waypoints == null || waypoints.size() < 2) {
            return 0.0;
        }
        SimulationWaypoint first = waypoints.getFirst();
        if (first.headingAtWaypoint() != null) {
            return first.headingAtWaypoint();
        }
        for (int i = 0; i < waypoints.size() - 1; i++) {
            SimulationWaypoint a = waypoints.get(i);
            SimulationWaypoint b = waypoints.get(i + 1);
            if (GeoMath.haversineMeters(a.lat(), a.lon(), b.lat(), b.lon()) > 0.5) {
                return GeoMath.initialBearingDegrees(a.lat(), a.lon(), b.lat(), b.lon());
            }
        }
        return 0.0;
    }

    public static void rebuildSegments(SimulationSessionRuntime runtime) {
        int segCount = Math.max(0, runtime.waypoints.size() - 1);
        CachedSegment[] segs = new CachedSegment[segCount];
        double total = 0.0;
        for (int i = 0; i < segCount; i++) {
            SimulationWaypoint p1 = runtime.waypoints.get(i);
            SimulationWaypoint p2 = runtime.waypoints.get(i + 1);
            double horiz = GeoMath.haversineMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon());
            double dz = p2.alt() - p1.alt();
            double len3d = Math.hypot(horiz, Math.abs(dz));
            boolean verticalOnly = horiz <= 1.0;
            double bearing = horiz > 0.1 ? GeoMath.initialBearingDegrees(p1.lat(), p1.lon(), p2.lat(), p2.lon()) : 0.0;

            double baseSpeed = (p2.speed() != null && p2.speed() > 0.0) ? p2.speed() : runtime.cruiseSpeed;
            double maxVertRate = dz >= 0.0 ? MAX_CONTROLLED_CLIMB_MPS : MAX_CONTROLLED_DESCENT_MPS;
            double targetSpeed3d;
            if (verticalOnly) {
                targetSpeed3d = Math.min(baseSpeed, maxVertRate);
            } else if (Math.abs(dz) > 0.5 && len3d > 0.001) {
                double projectedVertRate = baseSpeed * (Math.abs(dz) / len3d);
                targetSpeed3d = projectedVertRate > maxVertRate
                        ? maxVertRate * (len3d / Math.abs(dz))
                        : baseSpeed;
            } else {
                targetSpeed3d = baseSpeed;
            }
            double safeLen3d = Math.max(0.001, len3d);
            double horizSpeed = verticalOnly ? 0.0 : targetSpeed3d * (horiz / safeLen3d);
            double vertSpeed = targetSpeed3d * (dz / safeLen3d);

            segs[i] = new CachedSegment(horiz, dz, len3d, bearing, targetSpeed3d, horizSpeed, vertSpeed, verticalOnly);
            total += len3d;
        }
        runtime.cachedSegments = segs;
        runtime.totalDistance = Math.max(total, 0.001);

        int n = runtime.waypoints.size();
        runtime.hasGroundTakeoffFirstSeg = n >= 2 && runtime.waypoints.get(0).alt() <= 1.0 && segs[0].horizM() <= 1.0;
        runtime.hasTwoPhaseTakeoff = n >= 3
                && segs[0].horizM() <= 2.0
                && runtime.waypoints.get(1).alt() <= TAKEOFF_SAFE_CLEARANCE_M + 0.5
                && runtime.waypoints.get(2).alt() > runtime.waypoints.get(1).alt() + 1.0;
        runtime.takeoffClimbEndSegment = runtime.hasTwoPhaseTakeoff ? 2 : 1;
        runtime.takeoffClimbTargetAlt = runtime.hasTwoPhaseTakeoff
                ? runtime.waypoints.get(2).alt()
                : ((n >= 2 && segs[0].horizM() <= 2.0) ? runtime.waypoints.get(1).alt() : runtime.defaultCruiseAlt);
        runtime.hasTerminalVerticalFinalSeg = n >= 2
                && runtime.waypoints.getLast().alt() <= 2.0
                && segs[n - 2].horizM() <= 2.0;
        runtime.hasTwoPhaseTerminalDescent = n >= 4
                && runtime.waypoints.getLast().alt() <= 2.0
                && runtime.waypoints.get(n - 2).alt() <= TAKEOFF_SAFE_CLEARANCE_M + 0.5
                && segs[n - 2].horizM() <= 2.0;
    }

    public void advance(SimulationSessionRuntime runtime, double dtSec) {
        boolean preserveAltitude = runtime.forcedDescentActive
                || runtime.targetAltitudeOverride != null
                || "motor_failure".equalsIgnoreCase(runtime.activeScenario)
                || runtime.currentBattery <= 5.0;

        if (dtSec <= 0.0) {
            runtime.lastYawRateRadPerSec = 0.0;
            return;
        }

        double remainingDt = dtSec;
        while (remainingDt > 1e-9 && runtime.currentSegment < runtime.cachedSegments.length) {
            CachedSegment seg = runtime.cachedSegments[runtime.currentSegment];
            double segSpeed = Math.max(0.1, seg.targetSpeed3dMps());
            double remDistInSeg = Math.max(0.0, seg.len3dM() - runtime.distanceInSegment);
            double timeToFinishSeg = remDistInSeg / segSpeed;

            if (remainingDt < timeToFinishSeg) {
                double moveDist = segSpeed * remainingDt;
                runtime.distanceInSegment += moveDist;
                runtime.cumulativeTraveled += moveDist;
                remainingDt = 0.0;
            } else {
                runtime.cumulativeTraveled += remDistInSeg;
                remainingDt -= timeToFinishSeg;
                runtime.currentSegment++;
                runtime.distanceInSegment = 0.0;
                if (runtime.currentSegment < runtime.waypoints.size()) {
                    SimulationWaypoint reached = runtime.waypoints.get(runtime.currentSegment);
                    if (reached.headingAtWaypoint() != null) {
                        runtime.currentHeading = reached.headingAtWaypoint();
                    }
                    if (reached.hoverDurationSec() != null && reached.hoverDurationSec() > 0) {
                        runtime.remainingHoverSeconds = reached.hoverDurationSec();
                        runtime.currentLat = reached.lat();
                        runtime.currentLon = reached.lon();
                        if (!preserveAltitude) {
                            runtime.currentAlt = reached.alt();
                        }
                        runtime.lastYawRateRadPerSec = 0.0;
                        return;
                    }
                }
            }
        }

        if (runtime.currentSegment >= runtime.cachedSegments.length) {
            SimulationWaypoint last = runtime.waypoints.getLast();
            runtime.currentLat = last.lat();
            runtime.currentLon = last.lon();
            if (!preserveAltitude) {
                runtime.currentAlt = last.alt();
            }
            if (last.headingAtWaypoint() != null) {
                runtime.currentHeading = last.headingAtWaypoint();
            }
            runtime.cumulativeTraveled = runtime.totalDistance;
            runtime.lastYawRateRadPerSec = 0.0;
            return;
        }

        SimulationWaypoint p1 = runtime.waypoints.get(runtime.currentSegment);
        SimulationWaypoint p2 = runtime.waypoints.get(runtime.currentSegment + 1);
        CachedSegment seg = runtime.cachedSegments[runtime.currentSegment];
        double segLen = Math.max(seg.len3dM(), 0.001);
        double fraction = Math.min(1.0, runtime.distanceInSegment / segLen);

        runtime.currentLat = p1.lat() + fraction * (p2.lat() - p1.lat());
        runtime.currentLon = p1.lon() + fraction * (p2.lon() - p1.lon());
        if (!preserveAltitude) {
            runtime.currentAlt = p1.alt() + fraction * (p2.alt() - p1.alt());
        }
        if (seg.horizM() > 0.1) {
            double targetHeading = seg.bearingDeg();
            double deltaDeg = (((targetHeading - runtime.currentHeading) % 360.0) + 540.0) % 360.0 - 180.0;
            double maxTurnDeg = MAX_YAW_RATE_DEG_PER_SEC * dtSec;
            double appliedTurnDeg = Math.max(-maxTurnDeg, Math.min(maxTurnDeg, deltaDeg));
            runtime.currentHeading = (runtime.currentHeading + appliedTurnDeg + 360.0) % 360.0;
            runtime.lastYawRateRadPerSec = Math.toRadians(appliedTurnDeg) / dtSec;
        } else {
            runtime.lastYawRateRadPerSec = 0.0;
        }
    }

    public boolean applyMotorFailureGlide(
            SimulationSessionRuntime runtime,
            double timeStepSeconds,
            double descentRateMps) {
        runtime.speed = Math.max(3.0, runtime.speed * Math.exp(-MOTOR_FAILURE_DRAG_K * timeStepSeconds));
        runtime.lastYawRateRadPerSec = 0.0;
        double glideDist = runtime.speed * timeStepSeconds;
        double headingRad = Math.toRadians(runtime.currentHeading);
        double invCosLat = runtime.getInvCosLat();
        runtime.currentLat += (glideDist * Math.cos(headingRad) / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
        runtime.currentLon += (glideDist * Math.sin(headingRad) * invCosLat / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
        runtime.currentAlt = Math.max(0.0, runtime.currentAlt - (descentRateMps * timeStepSeconds));
        return runtime.currentAlt <= 0.0;
    }

    public double computePowerDrawWatts(
            SimulationSessionRuntime runtime,
            double horizSpeedMps,
            double vertSpeedMps,
            double altitudeM) {
        if (runtime.emergencyStopActive || "motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
            return 18.0;
        }
        if (altitudeM <= 0.5 && horizSpeedMps <= 0.5 && Math.abs(vertSpeedMps) <= 0.1) {
            return 18.0;
        }
        double basePower = horizSpeedMps > 0.5 ? (275.0 + horizSpeedMps * 6.2) : 340.0;
        double climbPower = vertSpeedMps > 0.0 ? (vertSpeedMps * 32.0) : (vertSpeedMps * 10.0);
        return Math.max(120.0, basePower + climbPower);
    }

    public double consumeNominalBattery(double currentBatteryPct, double powerDrawWatts, double timeStepSeconds) {
        double consumedWh = powerDrawWatts * (timeStepSeconds / 3600.0);
        return EnergyMath.remainingBatteryPct(currentBatteryPct, consumedWh, BATTERY_CAPACITY_WH, 100.0);
    }

    public String resolveFlightMode(SimulationSessionRuntime runtime, double segVertSpeed) {
        boolean isTerminalVerticalDescent = !runtime.takeoffClimbActive
                && !runtime.rtlActive
                && !runtime.divertLandingActive
                && runtime.isCurrentSegmentTerminalDescent();
        boolean isChangingAltitude = !runtime.forcedDescentActive
                && !runtime.rtlActive
                && !runtime.divertLandingActive
                && !runtime.takeoffClimbActive
                && !"motor_failure".equalsIgnoreCase(runtime.activeScenario)
                && !isTerminalVerticalDescent
                && ((runtime.targetAltitudeOverride != null
                        && Math.abs(runtime.targetAltitudeOverride - runtime.currentAlt) > 0.5)
                    || Math.abs(segVertSpeed) > 0.5);
        if (runtime.emergencyStopActive) {
            return "EMERGENCY_STOP";
        }
        if (runtime.forcedDescentActive) {
            return "LANDING";
        }
        if (runtime.rtlActive) {
            return "RTL";
        }
        if (runtime.divertLandingActive) {
            return "DIVERT";
        }
        if (runtime.takeoffClimbActive) {
            return "TAKEOFF";
        }
        if (isChangingAltitude) {
            return "ALTITUDE_CHANGE";
        }
        if (runtime.holdingByCommand) {
            return "LOITER";
        }
        if (runtime.activeScenario != null && !runtime.operatorOverride) {
            return "CONTINGENCY";
        }
        if (isTerminalVerticalDescent) {
            return "LANDING";
        }
        return "AUTONOMOUS";
    }

    public static String computeFlightPhase(RuntimeSnapshot snapshot) {
        if (snapshot.status() == SimulationStatus.COMPLETED) {
            return "LANDED";
        }
        if (snapshot.activeScenario() != null) {
            return "EMERGENCY";
        }
        if (snapshot.takeoffClimbActive()) {
            return "TAKEOFF";
        }
        if (snapshot.forcedDescentActive() || snapshot.terminalDescentActive()) {
            return "LANDING";
        }
        if (snapshot.holdingByCommand()
                || (snapshot.speed() <= 0.1 && Math.abs(snapshot.verticalSpeed()) <= 0.1)) {
            return "HOVER";
        }
        if (snapshot.verticalSpeed() > 0.5) {
            return "CLIMB";
        }
        if (snapshot.verticalSpeed() < -0.5) {
            return "DESCENT";
        }
        return "CRUISE";
    }

    public TelemetryFrame synthesizeTelemetryFrame(
            SimulationSessionRuntime runtime,
            double segHorizSpeed,
            double segVertSpeed,
            double powerDrawWatts,
            double timeStepSeconds,
            boolean c2Severed,
            String flightMode,
            EmergencyScenarioInjector scenarioInjector) {
        double invCosLat = runtime.getInvCosLat();
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double noiseLat = ((rng.nextGaussian() * 0.5) / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
        double noiseLon = ((rng.nextGaussian() * 0.5) * invCosLat / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
        double noiseAlt = runtime.currentAlt <= 0.2 ? 0.0 : rng.nextGaussian() * 0.25;
        double noiseHeading = rng.nextGaussian() * 1.0;
        double noiseSpeed = segHorizSpeed <= 0.1 ? 0.0 : rng.nextGaussian() * 0.1;

        double[] drift = scenarioInjector.computeScenarioPositionDriftDegrees(runtime, timeStepSeconds, invCosLat, rng);
        double effectiveLat = runtime.currentLat + noiseLat + drift[0];
        double effectiveLon = runtime.currentLon + noiseLon + drift[1];
        double effectiveAlt = Math.max(0.0, runtime.currentAlt + noiseAlt);
        double effectiveHeading = (runtime.currentHeading + noiseHeading + 360.0) % 360.0;
        double effectiveSpeed = Math.max(0.0, segHorizSpeed + noiseSpeed);

        double sigStrength = c2Severed ? 0.0
                : Math.max(45.0, Math.min(100.0, 96.0 - (runtime.cumulativeTraveled / 2000.0)));
        boolean gpsDegraded = !runtime.operatorOverride
                && "gps_failure".equalsIgnoreCase(runtime.activeScenario);
        double hdop = gpsDegraded ? 6.5 : 0.9;
        int sats = gpsDegraded ? 3 : 14;

        double pitch = Math.round((-Math.min(12.0, effectiveSpeed * 0.42)
                + Math.max(-8.0, Math.min(8.0, segVertSpeed * 1.1))) * 10.0) / 10.0;
        double rawRollDeg = effectiveSpeed > 0.5
                ? Math.toDegrees(Math.atan((effectiveSpeed * runtime.lastYawRateRadPerSec) / GRAVITY_MPS2))
                : 0.0;
        double roll = Math.round(Math.max(-25.0, Math.min(25.0, rawRollDeg)) * 10.0) / 10.0;
        double altitudeAgl = Math.round(effectiveAlt * 10.0) / 10.0;
        double batteryVoltage = Math.round((43.2 + (runtime.currentBattery / 100.0) * 7.2) * 100.0) / 100.0;
        double batteryTemperature = Math.round((31.5 + (effectiveSpeed > 1.0 ? 5.2 : 1.8)
                + ((100.0 - runtime.currentBattery) * 0.06)) * 10.0) / 10.0;
        double batteryDischargeRate = Math.round(powerDrawWatts * 10.0) / 10.0;
        String operationalStatus = (runtime.emergencyStopActive
                || "motor_failure".equalsIgnoreCase(runtime.activeScenario))
                        ? "emergency"
                        : ((effectiveAlt <= 0.5 && effectiveSpeed <= 0.5) ? "ground" : "airborne");
        double roundedHeading = Math.round(effectiveHeading * 10.0) / 10.0;

        return new TelemetryFrame(
                runtime.droneId,
                runtime.flightId,
                Math.round(effectiveLat * 1e7) / 1e7,
                Math.round(effectiveLon * 1e7) / 1e7,
                altitudeAgl,
                Math.round(effectiveSpeed * 10.0) / 10.0,
                roundedHeading,
                pitch,
                roll,
                roundedHeading,
                Math.round(runtime.currentBattery * 10.0) / 10.0,
                ZonedDateTime.now(),
                Math.round(segVertSpeed * 10.0) / 10.0,
                Math.round(sigStrength * 10.0) / 10.0,
                hdop,
                sats,
                flightMode,
                "simulation",
                altitudeAgl,
                batteryVoltage,
                batteryTemperature,
                batteryDischargeRate,
                operationalStatus,
                gpsDegraded ? "HA30m" : "HA3m",
                gpsDegraded ? "VA25m" : "VA3m");
    }

    public TelemetryFrame buildTouchdownTelemetryFrame(SimulationSessionRuntime runtime) {
        double batteryVoltage = Math.round((43.2 + (runtime.currentBattery / 100.0) * 7.2) * 100.0) / 100.0;
        double batteryTemperature = Math.round((31.5 + 1.8 + ((100.0 - runtime.currentBattery) * 0.06)) * 10.0) / 10.0;
        double roundedHeading = Math.round(runtime.currentHeading * 10.0) / 10.0;
        return new TelemetryFrame(
                runtime.droneId,
                runtime.flightId,
                Math.round(runtime.currentLat * 1e7) / 1e7,
                Math.round(runtime.currentLon * 1e7) / 1e7,
                0.0,
                0.0,
                roundedHeading,
                0.0,
                0.0,
                roundedHeading,
                Math.round(runtime.currentBattery * 10.0) / 10.0,
                ZonedDateTime.now(),
                0.0,
                96.0,
                0.9,
                14,
                "LANDED",
                "simulation",
                0.0,
                batteryVoltage,
                batteryTemperature,
                18.0,
                "ground",
                "HA3m",
                "VA3m");
    }
}
