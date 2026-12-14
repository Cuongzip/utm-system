package com.utm.mission.domain.engine;

import com.utm.mission.domain.model.BatteryCycleSegmentDomain;
import com.utm.mission.domain.model.DroneEnergyProfile;
import com.utm.mission.domain.model.MissionDroneScore;
import com.utm.mission.domain.model.MissionLegDomain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class MissionScoringPolicy {

    private final MissionEnergyCalculator energyCalculator;

    public MissionScoringPolicy(MissionEnergyCalculator energyCalculator) {
        this.energyCalculator = energyCalculator;
    }

    private record NormalizedCapability(String rawLabel, String lowerKey) {
    }

    public List<MissionDroneScore> scoreForMission(
            String departureHubId,
            Double missionPayloadKg,
            List<MissionLegDomain> legs,
            List<DroneEnergyProfile> availableDrones,
            List<String> requiredCapabilities) {
        if (availableDrones == null || availableDrones.isEmpty()) {
            return List.of();
        }
        double maxLegPayload = resolveMaxLegPayload(missionPayloadKg, legs);
        List<NormalizedCapability> reqCaps = normalizeCapabilities(requiredCapabilities);
        double poolAvgHours = computePoolAverageHours(availableDrones);

        List<MissionDroneScore> scores = new ArrayList<>(availableDrones.size());
        for (DroneEnergyProfile drone : availableDrones) {
            if (drone != null) {
                scores.add(evaluateMissionDrone(drone, departureHubId, maxLegPayload, legs, reqCaps, poolAvgHours));
            }
        }
        scores.sort(Comparator.comparing(MissionDroneScore::finalScore).reversed());
        return scores;
    }

    public List<MissionDroneScore> scoreForSingleLeg(
            MissionLegDomain leg,
            List<DroneEnergyProfile> candidateDrones,
            List<String> requiredCapabilities) {
        if (leg == null || candidateDrones == null || candidateDrones.isEmpty()) {
            return List.of();
        }
        List<NormalizedCapability> reqCaps = normalizeCapabilities(requiredCapabilities);
        double poolAvgHours = computePoolAverageHours(candidateDrones);

        List<MissionDroneScore> scores = new ArrayList<>(candidateDrones.size());
        for (DroneEnergyProfile drone : candidateDrones) {
            if (drone != null) {
                scores.add(evaluateSingleLegDrone(drone, leg, reqCaps, poolAvgHours));
            }
        }
        scores.sort(Comparator.comparing(MissionDroneScore::finalScore).reversed());
        return scores;
    }

    private MissionDroneScore evaluateMissionDrone(
            DroneEnergyProfile drone,
            String requiredHubId,
            double requiredPayloadKg,
            List<MissionLegDomain> legs,
            List<NormalizedCapability> normalizedReqCaps,
            double poolAvgHours) {
        MissionDroneScore rejected = rejectIfPayloadOrCapabilityIneligible(drone, requiredPayloadKg, normalizedReqCaps);
        if (rejected != null) {
            return rejected;
        }
        List<BatteryCycleSegmentDomain> segments = energyCalculator.calculateCumulativeBatterySegments(legs, drone, 1.0);
        return evaluateAndScoreSegments(drone, requiredHubId, requiredPayloadKg, segments, poolAvgHours);
    }

    private MissionDroneScore evaluateSingleLegDrone(
            DroneEnergyProfile drone,
            MissionLegDomain leg,
            List<NormalizedCapability> normalizedReqCaps,
            double poolAvgHours) {
        MissionDroneScore rejected = rejectIfPayloadOrCapabilityIneligible(
                drone, leg.payloadWeightKg(), normalizedReqCaps);
        if (rejected != null) {
            return rejected;
        }
        double legEnergyWh = energyCalculator.estimateEnergyWh(
                leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone);
        BatteryCycleSegmentDomain singleSegment = new BatteryCycleSegmentDomain(
                0, leg.legIndex(), leg.legIndex(), true, legEnergyWh, List.of(leg.legIndex()));
        return evaluateAndScoreSegments(
                drone, leg.departureHubId(), leg.payloadWeightKg(), List.of(singleSegment), poolAvgHours);
    }

    private MissionDroneScore rejectIfPayloadOrCapabilityIneligible(
            DroneEnergyProfile drone,
            double requiredPayloadKg,
            List<NormalizedCapability> normalizedReqCaps) {
        double maxPayload = drone.maxPayloadKg() != null
                ? drone.maxPayloadKg() : MissionEnergyCalculator.DEFAULT_MAX_PAYLOAD_KG;
        double batteryCapacity = drone.batteryCapacityWh() != null
                ? drone.batteryCapacityWh() : MissionEnergyCalculator.DEFAULT_BATTERY_CAPACITY_WH;

        if (maxPayload < requiredPayloadKg) {
            String reason = String.format(Locale.ROOT,
                    "Insufficient payload capacity (%.1f kg < %.1f kg required)",
                    maxPayload, requiredPayloadKg);
            return new MissionDroneScore(
                    drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                    maxPayload, batteryCapacity, 0.0, 0.0, false, reason,
                    "MISSION_INELIGIBLE_PAYLOAD",
                    Map.of("maxPayloadKg", fmt1(maxPayload), "requiredPayloadKg", fmt1(requiredPayloadKg)),
                    0.0);
        }

        if (!normalizedReqCaps.isEmpty()) {
            Set<String> droneCaps = drone.capabilities() != null
                    ? drone.capabilities().stream()
                            .filter(c -> c != null && !c.isBlank())
                            .map(c -> c.trim().toLowerCase(Locale.ROOT))
                            .collect(Collectors.toSet())
                    : Set.of();
            List<String> missingCaps = new ArrayList<>();
            for (NormalizedCapability req : normalizedReqCaps) {
                if (!droneCaps.contains(req.lowerKey())) {
                    missingCaps.add(req.rawLabel());
                }
            }
            if (!missingCaps.isEmpty()) {
                String joinedCaps = String.join(", ", missingCaps);
                String reason = "Missing required capabilities: " + joinedCaps;
                return new MissionDroneScore(
                        drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                        maxPayload, batteryCapacity, 0.0, 0.0, false, reason,
                        "MISSION_INELIGIBLE_CAPABILITIES",
                        Map.of("capabilities", joinedCaps),
                        0.0);
            }
        }
        return null;
    }

    private MissionDroneScore evaluateAndScoreSegments(
            DroneEnergyProfile drone,
            String requiredHubId,
            double requiredPayloadKg,
            List<BatteryCycleSegmentDomain> segments,
            double poolAvgHours) {
        double maxPayload = drone.maxPayloadKg() != null
                ? drone.maxPayloadKg() : MissionEnergyCalculator.DEFAULT_MAX_PAYLOAD_KG;
        double batteryCapacity = drone.batteryCapacityWh() != null
                ? drone.batteryCapacityWh() : MissionEnergyCalculator.DEFAULT_BATTERY_CAPACITY_WH;
        double currentBatteryPct = drone.currentBatteryPct() != null
                ? Math.max(0.0, Math.min(100.0, drone.currentBatteryPct())) : 100.0;
        double batteryHealthPct = drone.batteryHealthPct() != null
                ? Math.max(10.0, Math.min(100.0, drone.batteryHealthPct())) : 100.0;

        double initialUsableWh = energyCalculator.usableBatteryWh(drone, currentBatteryPct);
        double rechargedUsableWh = energyCalculator.usableBatteryWh(drone, 100.0);

        boolean eligible = true;
        String ineligibilityReason = null;
        String ineligibilityCode = null;
        Map<String, Object> ineligibilityParams = null;

        double maxSegmentEnergyWh = 0.0;
        double worstMarginPct = 100.0;

        for (BatteryCycleSegmentDomain segment : segments) {
            double segmentUsableWh = segment.usesInitialBattery() ? initialUsableWh : rechargedUsableWh;
            double segEnergy = segment.cumulativeEnergyWh();
            if (segEnergy > maxSegmentEnergyWh) {
                maxSegmentEnergyWh = segEnergy;
            }
            if (eligible && segmentUsableWh < segEnergy) {
                eligible = false;
                int segNum = segment.segmentIndex() + 1;
                int startLeg = segment.startLegIndex() + 1;
                int endLeg = segment.endLegIndex() + 1;
                ineligibilityReason = String.format(Locale.ROOT,
                        "Insufficient battery range on battery segment %d (legs %d-%d: cumulative %.1f Wh > usable %.1f Wh with 20%% reserve)",
                        segNum, startLeg, endLeg, segEnergy, segmentUsableWh);
                ineligibilityCode = "MISSION_INELIGIBLE_BATTERY";
                ineligibilityParams = Map.of(
                        "segment", segNum,
                        "startLeg", startLeg,
                        "endLeg", endLeg,
                        "cumulativeWh", fmt1(segEnergy),
                        "usableWh", fmt1(segmentUsableWh));
            }
            double segMargin = segmentUsableWh > 0
                    ? Math.max(0.0, Math.min(100.0, ((segmentUsableWh - segEnergy) / segmentUsableWh) * 100.0))
                    : 0.0;
            if (segMargin < worstMarginPct) {
                worstMarginPct = segMargin;
            }
        }

        if (segments.isEmpty()) {
            worstMarginPct = initialUsableWh > 0 ? 100.0 : 0.0;
        }
        double batteryMarginPct = Math.round(worstMarginPct * 10.0) / 10.0;

        double finalScore = 0.0;
        if (eligible) {
            double proximityScore = requiredHubId != null && requiredHubId.equals(drone.currentHubId()) ? 100.0
                    : (requiredHubId != null && requiredHubId.equals(drone.homeHubId()) ? 85.0 : 60.0);

            double payloadScore = requiredPayloadKg <= 0.001 ? 90.0
                    : Math.max(50.0, 100.0 - Math.abs((requiredPayloadKg / maxPayload) - 0.70) * 50.0);

            double totalHours = drone.totalFlightHours() != null ? Math.max(0.0, drone.totalFlightHours()) : 0.0;
            double utilizationScore = poolAvgHours <= 1e-6 ? 100.0
                    : Math.max(40.0, Math.min(100.0,
                            80.0 - ((totalHours - poolAvgHours) / Math.max(20.0, poolAvgHours)) * 40.0));

            double rawScore = (0.30 * batteryMarginPct)
                    + (0.25 * proximityScore)
                    + (0.20 * payloadScore)
                    + (0.15 * utilizationScore)
                    + (0.10 * batteryHealthPct);
            finalScore = Math.round(rawScore * 10.0) / 10.0;
        }

        return new MissionDroneScore(
                drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                maxPayload, batteryCapacity, maxSegmentEnergyWh, batteryMarginPct,
                eligible, ineligibilityReason, ineligibilityCode, ineligibilityParams, finalScore);
    }

    private double resolveMaxLegPayload(Double missionPayloadKg, List<MissionLegDomain> legs) {
        if (legs == null || legs.isEmpty()) {
            return missionPayloadKg != null ? missionPayloadKg : 0.0;
        }
        return legs.stream()
                .mapToDouble(MissionLegDomain::payloadWeightKg)
                .max()
                .orElse(missionPayloadKg != null ? missionPayloadKg : 0.0);
    }

    private List<NormalizedCapability> normalizeCapabilities(List<String> requiredCapabilities) {
        if (requiredCapabilities == null || requiredCapabilities.isEmpty()) {
            return List.of();
        }
        List<NormalizedCapability> normalized = new ArrayList<>(requiredCapabilities.size());
        Set<String> seen = new HashSet<>();
        for (String cap : requiredCapabilities) {
            if (cap != null && !cap.isBlank()) {
                String trimmed = cap.trim();
                String lower = trimmed.toLowerCase(Locale.ROOT);
                if (seen.add(lower)) {
                    normalized.add(new NormalizedCapability(trimmed, lower));
                }
            }
        }
        return normalized;
    }

    private double computePoolAverageHours(List<DroneEnergyProfile> drones) {
        double sum = 0.0;
        int count = 0;
        for (DroneEnergyProfile drone : drones) {
            if (drone != null) {
                sum += drone.totalFlightHours() != null ? Math.max(0.0, drone.totalFlightHours()) : 0.0;
                count++;
            }
        }
        return count > 0 ? (sum / count) : 0.0;
    }

    private static String fmt1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
