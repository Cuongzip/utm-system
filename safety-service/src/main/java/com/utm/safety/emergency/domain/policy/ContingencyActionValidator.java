package com.utm.safety.emergency.domain.policy;

import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DiversionHubCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DiversionRankingResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DroneEnergyProfile;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.PhysicsEnergyResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.RankedDiversionCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.Waypoint3D;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.WindVector;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class ContingencyActionValidator {

    private static final double DEFAULT_BATTERY_CAPACITY_WH = 500.0;
    private static final double DEFAULT_BATTERY_HEALTH_PCT = 95.0;
    private static final double DEFAULT_HOVER_POWER_W = 400.0;
    private static final double DEFAULT_CRUISE_POWER_W = 320.0;
    private static final double DEFAULT_CRUISE_SPEED_MS = 12.0;
    private static final double DEFAULT_WIND_TOLERANCE_MS = 12.0;
    private static final double RESERVE_BATTERY_PCT = 10.0;
    private static final double LANDING_HOVER_SECONDS = 90.0;
    private static final double CLIMB_SPEED_MPS = 4.0;
    private static final double CLIMB_POWER_MULTIPLIER = 1.25;
    private static final double WIND_DRAG_COEFFICIENT = 0.25;
    private static final double TAKEOFF_SAFE_CLEARANCE_M = 20.0;
    private static final double SLANT_CLIMB_GRADIENT = 0.30;
    private static final double MIN_SLANT_LEG_DISTANCE_M = 80.0;

    public PhysicsEnergyResult evaluatePhysicsEnergy(
            double distanceMeters,
            Double pathBearingDeg,
            double climbDeltaM,
            double batteryPct,
            DroneEnergyProfile profile,
            WindVector wind) {
        DroneEnergyProfile p = profile != null ? profile : DroneEnergyProfile.defaults();
        WindVector w = wind != null ? wind : WindVector.calm();
        double capacityWh = positiveOrDefault(p.batteryCapacityWh(), DEFAULT_BATTERY_CAPACITY_WH);
        double healthPct = positiveOrDefault(p.batteryHealthPct(), DEFAULT_BATTERY_HEALTH_PCT);
        double hoverPowerW = positiveOrDefault(p.hoverPowerW(), DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(p.cruisePowerW(), DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(p.cruiseSpeedMs(), DEFAULT_CRUISE_SPEED_MS);
        double windToleranceMs = positiveOrDefault(p.windToleranceMs(), DEFAULT_WIND_TOLERANCE_MS);

        double cruiseWh = computeLegCruiseEnergyWh(
                Math.max(0.0, distanceMeters), pathBearingDeg, cruisePowerW, cruiseSpeedMs,
                w.speedMs(), w.directionFromDeg(), windToleranceMs);
        if (Double.isInfinite(cruiseWh)) {
            return new PhysicsEnergyResult(100.0, Math.round((batteryPct - 100.0) * 10.0) / 10.0, false);
        }
        return finalizeEnergyResult(cruiseWh, Math.max(0.0, climbDeltaM), hoverPowerW, capacityWh, healthPct, batteryPct);
    }

    public PhysicsEnergyResult evaluatePathPhysicsEnergy(
            List<Waypoint3D> points,
            double startAltM,
            double batteryPct,
            DroneEnergyProfile profile,
            WindVector wind) {
        DroneEnergyProfile p = profile != null ? profile : DroneEnergyProfile.defaults();
        WindVector w = wind != null ? wind : WindVector.calm();
        double capacityWh = positiveOrDefault(p.batteryCapacityWh(), DEFAULT_BATTERY_CAPACITY_WH);
        double healthPct = positiveOrDefault(p.batteryHealthPct(), DEFAULT_BATTERY_HEALTH_PCT);
        double hoverPowerW = positiveOrDefault(p.hoverPowerW(), DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(p.cruisePowerW(), DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(p.cruiseSpeedMs(), DEFAULT_CRUISE_SPEED_MS);
        double windToleranceMs = positiveOrDefault(p.windToleranceMs(), DEFAULT_WIND_TOLERANCE_MS);

        double totalCruiseWh = 0.0;
        double totalClimbM = 0.0;
        double prevAlt = startAltM;
        if (points != null && !points.isEmpty()) {
            totalClimbM += Math.max(0.0, points.getFirst().alt() - prevAlt);
            prevAlt = points.getFirst().alt();
            for (int i = 0; i < points.size() - 1; i++) {
                Waypoint3D a = points.get(i);
                Waypoint3D b = points.get(i + 1);
                double legDistM = GeoMath.haversineMeters(a.lat(), a.lon(), b.lat(), b.lon());
                if (legDistM > 0.5) {
                    double bearing = GeoMath.initialBearingDegrees(a.lat(), a.lon(), b.lat(), b.lon());
                    double legWh = computeLegCruiseEnergyWh(
                            legDistM, bearing, cruisePowerW, cruiseSpeedMs,
                            w.speedMs(), w.directionFromDeg(), windToleranceMs);
                    if (Double.isInfinite(legWh)) {
                        return new PhysicsEnergyResult(100.0, Math.round((batteryPct - 100.0) * 10.0) / 10.0, false);
                    }
                    totalCruiseWh += legWh;
                }
                totalClimbM += Math.max(0.0, b.alt() - prevAlt);
                prevAlt = b.alt();
            }
        }
        return finalizeEnergyResult(totalCruiseWh, totalClimbM, hoverPowerW, capacityWh, healthPct, batteryPct);
    }

    public DiversionRankingResult rankFeasibleDiversionHubs(
            double curLat,
            double curLon,
            double climbDeltaM,
            double batteryPct,
            DroneEnergyProfile profile,
            WindVector wind,
            List<DiversionHubCandidate> hubs) {
        if (hubs == null || hubs.isEmpty()) {
            return new DiversionRankingResult(List.of(), false, false);
        }
        List<RankedDiversionCandidate> feasible = new ArrayList<>();
        boolean hasCapacityEligible = false;
        boolean failedBattery = false;
        for (DiversionHubCandidate hub : hubs) {
            if (hub == null) {
                continue;
            }
            if (hub.status() != null && !"active".equalsIgnoreCase(hub.status())) {
                continue;
            }
            if (hub.maxSimultaneousDrones() != null && hub.occupiedDrones() != null
                    && hub.occupiedDrones() >= hub.maxSimultaneousDrones()) {
                continue;
            }
            hasCapacityEligible = true;
            double distM = GeoMath.haversineMeters(curLat, curLon, hub.latitude(), hub.longitude());
            double bearingDeg = GeoMath.initialBearingDegrees(curLat, curLon, hub.latitude(), hub.longitude());
            PhysicsEnergyResult energy = evaluatePhysicsEnergy(distM, bearingDeg, climbDeltaM, batteryPct, profile, wind);
            if (!energy.feasible()) {
                failedBattery = true;
                continue;
            }
            feasible.add(new RankedDiversionCandidate(hub, distM, bearingDeg, energy));
        }
        feasible.sort(Comparator
                .comparingInt((RankedDiversionCandidate c) -> Boolean.TRUE.equals(c.hub().emiHazardPresent()) ? 1 : 0)
                .thenComparingInt(c -> Boolean.FALSE.equals(c.hub().geometryCompliant()) ? 1 : 0)
                .thenComparingDouble(c -> c.energy().requiredPct())
                .thenComparingDouble(RankedDiversionCandidate::distanceMeters));
        return new DiversionRankingResult(feasible, hasCapacityEligible, failedBattery);
    }

    public List<Waypoint3D> buildBacktrackPoints(
            List<List<Double>> routeCoords,
            double curLat,
            double curLon,
            double altM,
            double hubLat,
            double hubLon) {
        if (routeCoords == null || routeCoords.size() < 3) {
            return List.of();
        }
        List<Double> origin = routeCoords.getFirst();
        if (origin == null || origin.size() < 2 || origin.get(0) == null || origin.get(1) == null
                || GeoMath.haversineMeters(hubLat, hubLon, origin.get(1), origin.get(0)) > 50.0) {
            return List.of();
        }
        int bestSegIdx = findClosestSegmentIndex(routeCoords, curLat, curLon);
        List<Waypoint3D> points = new ArrayList<>();
        points.add(new Waypoint3D(curLat, curLon, altM));
        if (GeoMath.haversineMeters(curLat, curLon, hubLat, hubLon) > 15.0) {
            int maxPassedIdx = bestSegIdx >= 0 ? bestSegIdx : routeCoords.size() - 2;
            for (int i = maxPassedIdx; i >= 1; i--) {
                List<Double> c = routeCoords.get(i);
                if (c == null || c.size() < 2 || c.get(0) == null || c.get(1) == null) {
                    continue;
                }
                double wpLat = c.get(1);
                double wpLon = c.get(0);
                Waypoint3D prev = points.getLast();
                if (GeoMath.haversineMeters(curLat, curLon, wpLat, wpLon) > 5.0
                        && GeoMath.haversineMeters(wpLat, wpLon, hubLat, hubLon) > 25.0
                        && GeoMath.haversineMeters(prev.lat(), prev.lon(), wpLat, wpLon) > 5.0) {
                    double rawAlt = (c.size() >= 3 && c.get(2) != null && c.get(2) > TAKEOFF_SAFE_CLEARANCE_M)
                            ? c.get(2)
                            : altM;
                    points.add(new Waypoint3D(wpLat, wpLon, Math.max(altM, rawAlt)));
                }
            }
        }
        appendTwoPhasePadLandingPoints(points, hubLat, hubLon);
        return points.size() >= 2 ? points : List.of();
    }

    public List<Waypoint3D> buildTwoPhaseDirectPoints(
            double curLat,
            double curLon,
            double safeAlt,
            double destLat,
            double destLon) {
        List<Waypoint3D> points = new ArrayList<>(4);
        points.add(new Waypoint3D(curLat, curLon, safeAlt));
        appendTwoPhasePadLandingPoints(points, destLat, destLon);
        return points;
    }

    public WindVector extractWindVector(Map<String, Object> data) {
        Double speed = extractOptionalNumeric(data, "windSpeedMs", "windSpeed");
        Double dir = extractOptionalNumeric(data, "windDirectionDeg", "windDirDeg", "windDirection");
        return new WindVector(speed != null ? speed : 0.0, dir);
    }

    public Double extractBatteryFromData(Map<String, Object> data) {
        return extractOptionalNumeric(data, "batteryPercentage", "batteryPercent", "batteryLevel", "batteryPct");
    }

    public double resolveGroundRiskBufferFloor(Double flightGrbM, Double incidentAltitudeM) {
        if (flightGrbM != null && flightGrbM > 0.0) {
            return flightGrbM;
        }
        double alt = incidentAltitudeM != null ? incidentAltitudeM : 0.0;
        return alt > 0.0 ? Math.max(15.0, alt) : 15.0;
    }

    public double computeDescendTargetAltitude(Double currentAltM) {
        double current = currentAltM != null ? currentAltM : 50.0;
        double target = current >= 45.0 ? current - 30.0 : Math.max(5.0, current - 5.0);
        return Math.min(current, target);
    }

    public double computeClimbTargetAltitude(Double currentAltM) {
        double current = currentAltM != null ? currentAltM : 50.0;
        return Math.max(current, Math.min(120.0, current + 30.0));
    }

    private int findClosestSegmentIndex(List<List<Double>> coords, double curLat, double curLon) {
        int bestSegIdx = -1;
        double bestCrossSq = Double.MAX_VALUE;
        double lonScale = 111320.0 * Math.max(1e-6, Math.cos(Math.toRadians(curLat)));
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> a = coords.get(i);
            List<Double> b = coords.get(i + 1);
            if (a == null || b == null || a.size() < 2 || b.size() < 2
                    || a.get(0) == null || a.get(1) == null || b.get(0) == null || b.get(1) == null) {
                continue;
            }
            double ax = (a.get(0) - curLon) * lonScale;
            double ay = (a.get(1) - curLat) * 111320.0;
            double dx = ((b.get(0) - curLon) * lonScale) - ax;
            double dy = ((b.get(1) - curLat) * 111320.0) - ay;
            double lenSq = dx * dx + dy * dy;
            if (lenSq <= 4.0) {
                continue;
            }
            double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));
            double px = ax + t * dx;
            double py = ay + t * dy;
            double crossSq = px * px + py * py;
            if (crossSq < bestCrossSq) {
                bestCrossSq = crossSq;
                bestSegIdx = i;
            }
        }
        return bestSegIdx;
    }

    private void appendTwoPhasePadLandingPoints(List<Waypoint3D> points, double padLat, double padLon) {
        Waypoint3D last = points.getLast();
        double approachAlt = last.alt();
        double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, approachAlt);
        double horizM = GeoMath.haversineMeters(last.lat(), last.lon(), padLat, padLon);
        if (horizM >= MIN_SLANT_LEG_DISTANCE_M && approachAlt > hSafe + 0.5) {
            double desiredSlantM = (approachAlt - hSafe) / SLANT_CLIMB_GRADIENT;
            if (horizM > desiredSlantM + 5.0) {
                double frac = desiredSlantM / horizM;
                double todLat = padLat + frac * (last.lat() - padLat);
                double todLon = padLon + frac * (last.lon() - padLon);
                if (GeoMath.haversineMeters(last.lat(), last.lon(), todLat, todLon) > 2.0) {
                    points.add(new Waypoint3D(todLat, todLon, approachAlt));
                }
            }
        } else if (horizM > 2.0) {
            points.add(new Waypoint3D(padLat, padLon, approachAlt));
        }
        points.add(new Waypoint3D(padLat, padLon, hSafe));
        points.add(new Waypoint3D(padLat, padLon, 0.0));
    }

    private static double computeLegCruiseEnergyWh(
            double distanceMeters,
            Double pathBearingDeg,
            double cruisePowerW,
            double cruiseSpeedMs,
            double windSpeedMs,
            Double windDirDeg,
            double windToleranceMs) {
        if (distanceMeters <= 0.0) {
            return 0.0;
        }
        if (windSpeedMs > 0.0 && windDirDeg != null && pathBearingDeg != null) {
            EnergyMath.WindGroundSpeed wg = EnergyMath.computeWindGroundSpeed(
                    cruiseSpeedMs, pathBearingDeg, windSpeedMs, windDirDeg);
            if (!wg.flyable()) {
                return Double.POSITIVE_INFINITY;
            }
            double aeroFactor = 1.0 + 0.10 * (Math.abs(wg.crosswindMs()) / Math.max(1.0, windToleranceMs));
            return EnergyMath.cruiseEnergyWh(distanceMeters, wg.groundSpeedMs(), cruisePowerW, 1.0, aeroFactor);
        }
        double windFactor = EnergyMath.scalarWindFactor(windSpeedMs, windToleranceMs, WIND_DRAG_COEFFICIENT);
        return EnergyMath.cruiseEnergyWh(distanceMeters, cruiseSpeedMs, cruisePowerW, 1.0, windFactor);
    }

    private static PhysicsEnergyResult finalizeEnergyResult(
            double cruiseWh,
            double positiveClimbM,
            double hoverPowerW,
            double capacityWh,
            double healthPct,
            double batteryPct) {
        double hoverWh = EnergyMath.hoverEnergyWh(LANDING_HOVER_SECONDS, hoverPowerW, 1.0);
        double climbWh = EnergyMath.climbEnergyWh(
                positiveClimbM, CLIMB_SPEED_MPS, hoverPowerW, CLIMB_POWER_MULTIPLIER, 1.0);
        double totalRequiredWh = cruiseWh + hoverWh + climbWh;
        double effectiveCapacityWh = Math.max(1.0, capacityWh * (healthPct / 100.0));
        double requiredPct = ((totalRequiredWh / effectiveCapacityWh) * 100.0) + RESERVE_BATTERY_PCT;
        double roundedRequiredPct = Math.round(requiredPct * 10.0) / 10.0;
        double marginPct = Math.round((batteryPct - roundedRequiredPct) * 10.0) / 10.0;
        return new PhysicsEnergyResult(roundedRequiredPct, marginPct, batteryPct >= roundedRequiredPct);
    }

    private static double positiveOrDefault(Double value, double fallback) {
        return value != null && value > 0.0 ? value : fallback;
    }

    private static Double extractOptionalNumeric(Map<String, Object> data, String... keys) {
        if (data == null || data.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            Object val = data.get(key);
            if (val instanceof Number num) {
                return num.doubleValue();
            }
            if (val instanceof String str && !str.isBlank()) {
                try {
                    return Double.parseDouble(str.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }
}
