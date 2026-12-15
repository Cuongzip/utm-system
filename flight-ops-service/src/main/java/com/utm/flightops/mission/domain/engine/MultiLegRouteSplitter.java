package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.BatteryCycleSegmentDomain;
import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionLegDomain;
import com.utm.flightops.mission.domain.model.MissionWaypointNode;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MultiLegRouteSplitter {

    public static final double HUB_ANCHOR_THRESHOLD_M = 30.0;
    public static final double DEFAULT_CRUISING_ALTITUDE_AGL = 50.0;
    public static final long MIN_LEG_DURATION_SECONDS = 60L;

    private final MissionEnergyCalculator energyCalculator;

    public MultiLegRouteSplitter(MissionEnergyCalculator energyCalculator) {
        this.energyCalculator = energyCalculator;
    }

    public MissionEnergyCalculator energyCalculator() {
        return energyCalculator;
    }

    public List<MissionLegDomain> decomposeIntoLegs(
            String departureHubId,
            String arrivalHubId,
            Double missionPayloadWeightKg,
            List<MissionWaypointNode> waypoints,
            Map<String, MissionHubNode> hubMap) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }

        List<MissionLegDomain> legs = new ArrayList<>();
        String currentDepHubId = departureHubId;
        double currentPayloadKg = missionPayloadWeightKg != null ? Math.max(0.0, missionPayloadWeightKg) : 0.0;
        List<MissionWaypointNode> currentLegWaypoints = new ArrayList<>();

        for (int i = 0; i < waypoints.size(); i++) {
            MissionWaypointNode wp = waypoints.get(i);
            currentLegWaypoints.add(wp);

            boolean isLast = i == waypoints.size() - 1;
            boolean isHubStopover = wp != null && wp.isHubStopover();
            boolean isDuplicateDepartureAnchor = i == 0
                    && wp != null && wp.hubId() != null && wp.hubId().equals(currentDepHubId);
            boolean isTerminalArrivalAnchor = isLast
                    && wp != null && wp.hubId() != null && wp.hubId().equals(arrivalHubId);

            if (isHubStopover && !isDuplicateDepartureAnchor && !isTerminalArrivalAnchor) {
                String stopHubId = wp.hubId().trim();
                StopoverType stopType = (wp.stopoverType() != null && wp.stopoverType() != StopoverType.NONE)
                        ? wp.stopoverType()
                        : StopoverType.RECHARGE;
                int groundMinutes = wp.groundTimeMinutes() != null
                        ? Math.max(0, wp.groundTimeMinutes())
                        : stopType.getDefaultGroundTimeMinutes();

                legs.add(buildLegDomain(
                        legs.size(), currentDepHubId, stopHubId, stopType, groundMinutes,
                        currentPayloadKg, currentLegWaypoints, hubMap));

                double delta = wp.payloadDeltaKg() != null ? wp.payloadDeltaKg() : 0.0;
                currentPayloadKg = Math.max(0.0, currentPayloadKg + delta);
                currentDepHubId = stopHubId;
                currentLegWaypoints = new ArrayList<>();
                currentLegWaypoints.add(wp);
            }
        }

        if (!currentLegWaypoints.isEmpty()) {
            boolean alreadyLandedAtArrival = currentLegWaypoints.size() == 1
                    && !legs.isEmpty()
                    && currentDepHubId != null
                    && currentDepHubId.equals(arrivalHubId)
                    && currentLegWaypoints.getFirst() != null
                    && currentLegWaypoints.getFirst().hubId() != null
                    && currentLegWaypoints.getFirst().hubId().equals(arrivalHubId);
            if (!alreadyLandedAtArrival) {
                legs.add(buildLegDomain(
                        legs.size(), currentDepHubId, arrivalHubId, StopoverType.NONE, 0,
                        currentPayloadKg, currentLegWaypoints, hubMap));
            }
        }

        return legs;
    }

    public double calculateRouteDistanceMeters(List<MissionWaypointNode> waypoints) {
        if (waypoints == null || waypoints.size() < 2) {
            return 0.0;
        }
        double total = 0.0;
        for (int i = 0; i < waypoints.size() - 1; i++) {
            MissionWaypointNode a = waypoints.get(i);
            MissionWaypointNode b = waypoints.get(i + 1);
            if (a != null && b != null
                    && a.latitude() != null && a.longitude() != null
                    && b.latitude() != null && b.longitude() != null) {
                total += GeoMath.haversineMeters(a.latitude(), a.longitude(), b.latitude(), b.longitude());
            }
        }
        return Math.round(total * 100.0) / 100.0;
    }

    public double calculateAnchoredDistance(
            List<MissionWaypointNode> waypoints,
            MissionHubNode depHub,
            MissionHubNode arrHub) {
        if (waypoints == null || waypoints.isEmpty()) {
            return 0.0;
        }
        List<double[]> points = buildAnchoredCoordinates(waypoints, depHub, arrHub);
        double total = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            total += GeoMath.haversineMeters(
                    points.get(i)[0], points.get(i)[1], points.get(i + 1)[0], points.get(i + 1)[1]);
        }
        return Math.round(total * 100.0) / 100.0;
    }

    public List<double[]> buildAnchoredCoordinates(
            List<MissionWaypointNode> waypoints,
            MissionHubNode depHub,
            MissionHubNode arrHub) {
        List<double[]> rawWaypoints = new ArrayList<>();
        Double firstAirAlt = null;
        Double lastAirAlt = null;

        if (waypoints != null) {
            for (MissionWaypointNode wp : waypoints) {
                if (wp != null && wp.latitude() != null && wp.longitude() != null) {
                    double alt = wp.altitude() != null ? Math.max(0.0, wp.altitude()) : DEFAULT_CRUISING_ALTITUDE_AGL;
                    if (alt > 0.0) {
                        if (firstAirAlt == null) {
                            firstAirAlt = alt;
                        }
                        lastAirAlt = alt;
                    }
                    rawWaypoints.add(new double[] { wp.latitude(), wp.longitude(), alt });
                }
            }
        }

        double departureCruiseAlt = firstAirAlt != null ? firstAirAlt : DEFAULT_CRUISING_ALTITUDE_AGL;
        double arrivalCruiseAlt = lastAirAlt != null ? lastAirAlt : departureCruiseAlt;
        List<double[]> points = new ArrayList<>();

        if (depHub != null && depHub.latitude() != null && depHub.longitude() != null) {
            points.add(new double[] { depHub.latitude(), depHub.longitude(), 0.0 });
            points.add(new double[] { depHub.latitude(), depHub.longitude(), departureCruiseAlt });
        }

        int lastIdx = rawWaypoints.size() - 1;
        for (int i = 0; i < rawWaypoints.size(); i++) {
            double[] pt = rawWaypoints.get(i);
            if (i == 0 && pt[2] <= 0.0 && depHub != null && depHub.latitude() != null && depHub.longitude() != null
                    && GeoMath.haversineMeters(depHub.latitude(), depHub.longitude(), pt[0], pt[1])
                            <= HUB_ANCHOR_THRESHOLD_M) {
                continue;
            }
            if (i == lastIdx && pt[2] <= 0.0 && arrHub != null && arrHub.latitude() != null
                    && arrHub.longitude() != null
                    && GeoMath.haversineMeters(arrHub.latitude(), arrHub.longitude(), pt[0], pt[1])
                            <= HUB_ANCHOR_THRESHOLD_M) {
                continue;
            }
            if (pt[2] <= 0.0) {
                double transitionAlt = !points.isEmpty() && points.getLast()[2] > 0.0
                        ? points.getLast()[2]
                        : departureCruiseAlt;
                points.add(new double[] { pt[0], pt[1], transitionAlt });
                points.add(new double[] { pt[0], pt[1], 0.0 });
                if (i < rawWaypoints.size() - 1) {
                    double nextAlt = rawWaypoints.get(i + 1)[2] > 0.0 ? rawWaypoints.get(i + 1)[2] : arrivalCruiseAlt;
                    points.add(new double[] { pt[0], pt[1], nextAlt });
                }
            } else {
                points.add(pt);
            }
        }

        if (arrHub != null && arrHub.latitude() != null && arrHub.longitude() != null) {
            if (points.isEmpty() || points.getLast()[2] > 0.0
                    || GeoMath.haversineMeters(arrHub.latitude(), arrHub.longitude(),
                            points.getLast()[0], points.getLast()[1]) > HUB_ANCHOR_THRESHOLD_M) {
                points.add(new double[] { arrHub.latitude(), arrHub.longitude(), arrivalCruiseAlt });
                points.add(new double[] { arrHub.latitude(), arrHub.longitude(), 0.0 });
            }
        }

        return points;
    }

    public long computeLegDurationSeconds(
            MissionLegDomain leg,
            DroneEnergyProfile drone,
            Map<String, MissionHubNode> hubMap) {
        if (leg == null) {
            return MIN_LEG_DURATION_SECONDS;
        }
        double defaultSpeed = energyCalculator.resolveCruiseSpeedMs(drone);
        MissionHubNode depHub = hubMap != null && leg.departureHubId() != null ? hubMap.get(leg.departureHubId()) : null;
        MissionHubNode arrHub = hubMap != null && leg.arrivalHubId() != null ? hubMap.get(leg.arrivalHubId()) : null;

        List<MissionWaypointNode> wps = leg.waypoints();
        if (wps == null || wps.isEmpty()) {
            return Math.max(MIN_LEG_DURATION_SECONDS,
                    Math.round((leg.distanceMeters() / defaultSpeed) + leg.totalHoverSeconds()));
        }

        double totalSeconds = 0.0;
        double prevLat = depHub != null && depHub.latitude() != null ? depHub.latitude() : wps.getFirst().latitude();
        double prevLon = depHub != null && depHub.longitude() != null ? depHub.longitude() : wps.getFirst().longitude();
        double prevAlt = 0.0;

        for (MissionWaypointNode wp : wps) {
            if (wp == null || wp.latitude() == null || wp.longitude() == null) {
                continue;
            }
            double targetAlt = wp.altitude() != null ? Math.max(0.0, wp.altitude()) : DEFAULT_CRUISING_ALTITUDE_AGL;
            double segDist = GeoMath.haversineMeters(prevLat, prevLon, wp.latitude(), wp.longitude());
            double segSpeed = wp.speedToWaypoint() != null && wp.speedToWaypoint() > 0
                    ? wp.speedToWaypoint()
                    : defaultSpeed;
            double horizSec = segDist / segSpeed;
            double vertSec = Math.abs(targetAlt - prevAlt) / MissionEnergyCalculator.DEFAULT_CLIMB_SPEED_MS;
            totalSeconds += segDist > 2.0 ? Math.max(horizSec, vertSec) : (horizSec + vertSec);

            prevLat = wp.latitude();
            prevLon = wp.longitude();
            prevAlt = targetAlt;
        }

        if (arrHub != null && arrHub.latitude() != null && arrHub.longitude() != null) {
            double finalDist = GeoMath.haversineMeters(prevLat, prevLon, arrHub.latitude(), arrHub.longitude());
            double horizSec = finalDist / defaultSpeed;
            double vertSec = Math.abs(prevAlt) / MissionEnergyCalculator.DEFAULT_CLIMB_SPEED_MS;
            totalSeconds += finalDist > 2.0 ? Math.max(horizSec, vertSec) : (horizSec + vertSec);
        } else if (prevAlt > 0.0) {
            totalSeconds += prevAlt / MissionEnergyCalculator.DEFAULT_CLIMB_SPEED_MS;
        }

        return Math.max(MIN_LEG_DURATION_SECONDS, Math.round(totalSeconds + leg.totalHoverSeconds()));
    }

    public List<BatteryCycleSegmentDomain> calculateCumulativeBatterySegments(
            List<MissionLegDomain> legs, DroneEnergyProfile drone, double windFactor) {
        return energyCalculator.calculateCumulativeBatterySegments(legs, drone, windFactor);
    }

    public Map<Integer, Double> computeExpectedInitialBatteryPcts(
            List<MissionLegDomain> legs, DroneEnergyProfile drone, double windFactor) {
        return energyCalculator.computeExpectedInitialBatteryPcts(legs, drone, windFactor);
    }

    private MissionLegDomain buildLegDomain(
            int legIndex,
            String depHubId,
            String arrHubId,
            StopoverType stopoverType,
            int groundMinutes,
            double payloadKg,
            List<MissionWaypointNode> legWaypoints,
            Map<String, MissionHubNode> hubMap) {
        MissionHubNode depHub = hubMap != null && depHubId != null ? hubMap.get(depHubId) : null;
        MissionHubNode arrHub = hubMap != null && arrHubId != null ? hubMap.get(arrHubId) : null;
        double distanceMeters = calculateAnchoredDistance(legWaypoints, depHub, arrHub);
        double hoverSeconds = energyCalculator.extractTotalHoverSeconds(legWaypoints);
        double estimatedEnergyWh = energyCalculator.estimateEnergyWh(distanceMeters, hoverSeconds, payloadKg, null);
        return new MissionLegDomain(
                legIndex, depHubId, arrHubId, stopoverType, groundMinutes,
                payloadKg, distanceMeters, hoverSeconds, estimatedEnergyWh, List.copyOf(legWaypoints));
    }
}
