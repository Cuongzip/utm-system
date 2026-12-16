package com.utm.flightops.fleet.domain.engine;

import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.CandidateDrone;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.LegScoreResult;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.LegSpec;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import com.utm.starter.math.EnergyMath;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class UnifiedMissionLegScoringEngine {

    public static final double DEFAULT_CRUISE_POWER_W = 200.0;
    public static final double DEFAULT_HOVER_POWER_W = 250.0;
    public static final double DEFAULT_CRUISE_SPEED_MS = 12.0;
    public static final double DEFAULT_MAX_PAYLOAD_KG = 5.0;
    public static final double DEFAULT_BATTERY_CAPACITY_WH = 500.0;
    public static final double RESERVE_FRACTION = EnergyMath.DEFAULT_RESERVE_FRACTION;
    private static final double K_PAYLOAD = 0.50;
    private static final double CLIMB_SURCHARGE = 0.15;

    private record NormalizedCapability(String rawLabel, String lowerKey) {
    }

    private record BatteryCycleSegment(
            int segmentIndex,
            int startLegIndex,
            int endLegIndex,
            boolean usesInitialBattery,
            double cumulativeEnergyWh
    ) {
    }

    public List<LegScoreResult> scoreForMission(
            String departureHubId,
            Double missionPayloadKg,
            List<LegSpec> legs,
            List<CandidateDrone> candidates,
            List<String> requiredCapabilities,
            ScoringWeights weights) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        ScoringWeights effectiveWeights = weights != null ? weights : ScoringWeights.balancedDefault();
        double maxLegPayload = resolveMaxLegPayload(missionPayloadKg, legs);
        List<NormalizedCapability> reqCaps = normalizeCapabilities(requiredCapabilities);
        double poolAvgHours = computePoolAverageHours(candidates);

        List<LegScoreResult> scores = new ArrayList<>(candidates.size());
        for (CandidateDrone drone : candidates) {
            if (drone != null) {
                scores.add(evaluateMissionDrone(
                        drone, departureHubId, maxLegPayload, legs, reqCaps, poolAvgHours, effectiveWeights));
            }
        }
        scores.sort(Comparator.comparing(LegScoreResult::finalScore).reversed());
        return scores;
    }

    public List<LegScoreResult> scoreForSingleLeg(
            LegSpec leg,
            List<CandidateDrone> candidates,
            List<String> requiredCapabilities,
            ScoringWeights weights) {
        if (leg == null || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        ScoringWeights effectiveWeights = weights != null ? weights : ScoringWeights.balancedDefault();
        List<NormalizedCapability> reqCaps = normalizeCapabilities(requiredCapabilities);
        double poolAvgHours = computePoolAverageHours(candidates);

        List<LegScoreResult> scores = new ArrayList<>(candidates.size());
        for (CandidateDrone drone : candidates) {
            if (drone != null) {
                scores.add(evaluateSingleLegDrone(drone, leg, reqCaps, poolAvgHours, effectiveWeights));
            }
        }
        scores.sort(Comparator.comparing(LegScoreResult::finalScore).reversed());
        return scores;
    }

    private LegScoreResult evaluateMissionDrone(
            CandidateDrone drone,
            String requiredHubId,
            double requiredPayloadKg,
            List<LegSpec> legs,
            List<NormalizedCapability> reqCaps,
            double poolAvgHours,
            ScoringWeights weights) {
        LegScoreResult rejected = rejectIfPayloadOrCapabilityIneligible(drone, requiredPayloadKg, reqCaps);
        if (rejected != null) {
            return rejected;
        }
        List<BatteryCycleSegment> segments = calculateCumulativeSegments(legs, drone);
        return evaluateAndScoreSegments(drone, requiredHubId, requiredPayloadKg, segments, poolAvgHours, weights);
    }

    private LegScoreResult evaluateSingleLegDrone(
            CandidateDrone drone,
            LegSpec leg,
            List<NormalizedCapability> reqCaps,
            double poolAvgHours,
            ScoringWeights weights) {
        LegScoreResult rejected = rejectIfPayloadOrCapabilityIneligible(drone, leg.payloadWeightKg(), reqCaps);
        if (rejected != null) {
            return rejected;
        }
        double legEnergyWh = estimateLegEnergyWh(
                leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone);
        BatteryCycleSegment singleSegment = new BatteryCycleSegment(
                0, leg.legIndex(), leg.legIndex(), true, legEnergyWh);
        return evaluateAndScoreSegments(
                drone, leg.departureHubId(), leg.payloadWeightKg(), List.of(singleSegment), poolAvgHours, weights);
    }

    private LegScoreResult rejectIfPayloadOrCapabilityIneligible(
            CandidateDrone drone, double requiredPayloadKg, List<NormalizedCapability> reqCaps) {
        double maxPayload = resolveMaxPayloadKg(drone);
        double batteryCapacity = resolveCapacityWh(drone);

        if (maxPayload < requiredPayloadKg) {
            String reason = String.format(Locale.ROOT,
                    "Insufficient payload capacity (%.1f kg < %.1f kg required)",
                    maxPayload, requiredPayloadKg);
            return new LegScoreResult(
                    drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                    maxPayload, batteryCapacity, 0.0, 0.0, false, reason,
                    "MISSION_INELIGIBLE_PAYLOAD",
                    Map.of("maxPayloadKg", fmt1(maxPayload), "requiredPayloadKg", fmt1(requiredPayloadKg)),
                    0.0);
        }

        if (!reqCaps.isEmpty()) {
            List<String> rawDroneCaps = drone.capabilities();
            Set<String> droneCapsSet = reqCaps.size() > 16
                    ? (rawDroneCaps != null
                            ? rawDroneCaps.stream()
                                    .filter(c -> c != null && !c.isBlank())
                                    .map(ScoringSupport::normalizeSingle)
                                    .collect(Collectors.toSet())
                            : Set.of())
                    : null;
            List<String> missingCaps = null;
            for (int i = 0, n = reqCaps.size(); i < n; i++) {
                NormalizedCapability req = reqCaps.get(i);
                boolean present = droneCapsSet != null
                        ? droneCapsSet.contains(req.lowerKey())
                        : ScoringSupport.hasCapability(rawDroneCaps, req.lowerKey());
                if (!present) {
                    if (missingCaps == null) {
                        missingCaps = new ArrayList<>(n - i);
                    }
                    missingCaps.add(req.rawLabel());
                }
            }
            if (missingCaps != null) {
                String joinedCaps = String.join(", ", missingCaps);
                return new LegScoreResult(
                        drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                        maxPayload, batteryCapacity, 0.0, 0.0, false,
                        "Missing required capabilities: " + joinedCaps,
                        "MISSION_INELIGIBLE_CAPABILITIES",
                        Map.of("capabilities", joinedCaps),
                        0.0);
            }
        }
        return null;
    }

    private LegScoreResult evaluateAndScoreSegments(
            CandidateDrone drone,
            String requiredHubId,
            double requiredPayloadKg,
            List<BatteryCycleSegment> segments,
            double poolAvgHours,
            ScoringWeights weights) {
        double maxPayload = resolveMaxPayloadKg(drone);
        double batteryCapacity = resolveCapacityWh(drone);
        double currentBatteryPct = drone.currentBatteryPct() != null
                ? Math.max(0.0, Math.min(100.0, drone.currentBatteryPct())) : 100.0;
        double batteryHealthPct = resolveHealthPct(drone);

        double initialUsableWh = EnergyMath.usableBatteryWh(
                batteryCapacity, batteryHealthPct, currentBatteryPct, RESERVE_FRACTION);
        double rechargedUsableWh = EnergyMath.usableBatteryWh(
                batteryCapacity, batteryHealthPct, 100.0, RESERVE_FRACTION);

        boolean eligible = true;
        String ineligibilityReason = null;
        String ineligibilityCode = null;
        Map<String, Object> ineligibilityParams = null;

        double maxSegmentEnergyWh = 0.0;
        double worstMarginPct = 100.0;

        for (BatteryCycleSegment segment : segments) {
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
            double capabilityScore = requiredPayloadKg <= 0.001 ? 90.0
                    : Math.max(50.0, 100.0 - Math.abs((requiredPayloadKg / maxPayload) - 0.70) * 50.0);
            double totalHours = drone.totalFlightHours() != null ? Math.max(0.0, drone.totalFlightHours()) : 0.0;
            double utilizationScore = poolAvgHours <= 1e-6 ? 100.0
                    : Math.max(40.0, Math.min(100.0,
                            80.0 - ((totalHours - poolAvgHours) / Math.max(20.0, poolAvgHours)) * 40.0));

            double rawScore = (weights.proximity() * proximityScore)
                    + (weights.battery() * batteryMarginPct)
                    + (weights.capability() * capabilityScore)
                    + (weights.utilization() * utilizationScore)
                    + (weights.maintenance() * batteryHealthPct);
            finalScore = Math.round(rawScore * 10.0) / 10.0;
        }

        return new LegScoreResult(
                drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                maxPayload, batteryCapacity, maxSegmentEnergyWh, batteryMarginPct,
                eligible, ineligibilityReason, ineligibilityCode, ineligibilityParams, finalScore);
    }

    private List<BatteryCycleSegment> calculateCumulativeSegments(List<LegSpec> legs, CandidateDrone drone) {
        if (legs == null || legs.isEmpty()) {
            return List.of();
        }
        List<BatteryCycleSegment> segments = new ArrayList<>();
        int startLegIdx = legs.getFirst().legIndex();
        double cumulativeWh = 0.0;

        for (int i = 0; i < legs.size(); i++) {
            LegSpec leg = legs.get(i);
            cumulativeWh += estimateLegEnergyWh(
                    leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone);
            boolean isLastLeg = i == legs.size() - 1;
            if (leg.resetsBatteryAfterLeg() || isLastLeg) {
                segments.add(new BatteryCycleSegment(
                        segments.size(), startLegIdx, leg.legIndex(), segments.isEmpty(),
                        Math.round(cumulativeWh * 10.0) / 10.0));
                cumulativeWh = 0.0;
                if (!isLastLeg) {
                    startLegIdx = legs.get(i + 1).legIndex();
                }
            }
        }
        return segments;
    }

    private double estimateLegEnergyWh(
            double distanceMeters, double hoverSeconds, double payloadKg, CandidateDrone drone) {
        double payloadFactor = EnergyMath.payloadFactor(
                Math.max(0.0, payloadKg), resolveMaxPayloadKg(drone), K_PAYLOAD);
        double cruiseWh = EnergyMath.cruiseEnergyWh(
                Math.max(0.0, distanceMeters), resolveCruiseSpeedMs(drone), resolveCruisePowerW(drone),
                payloadFactor, 1.0);
        double hoverWh = EnergyMath.hoverEnergyWh(
                Math.max(0.0, hoverSeconds), resolveHoverPowerW(drone), payloadFactor);
        double climbWh = (cruiseWh + hoverWh) * CLIMB_SURCHARGE;
        return Math.round((cruiseWh + hoverWh + climbWh) * 10.0) / 10.0;
    }

    private double resolveMaxLegPayload(Double missionPayloadKg, List<LegSpec> legs) {
        if (legs == null || legs.isEmpty()) {
            return missionPayloadKg != null ? missionPayloadKg : 0.0;
        }
        return legs.stream()
                .mapToDouble(LegSpec::payloadWeightKg)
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

    private double computePoolAverageHours(List<CandidateDrone> drones) {
        double sum = 0.0;
        int count = 0;
        for (CandidateDrone drone : drones) {
            if (drone != null) {
                sum += drone.totalFlightHours() != null ? Math.max(0.0, drone.totalFlightHours()) : 0.0;
                count++;
            }
        }
        return count > 0 ? (sum / count) : 0.0;
    }

    private double resolveCapacityWh(CandidateDrone drone) {
        return drone != null && drone.batteryCapacityWh() != null && drone.batteryCapacityWh() > 0
                ? drone.batteryCapacityWh() : DEFAULT_BATTERY_CAPACITY_WH;
    }

    private double resolveHealthPct(CandidateDrone drone) {
        return drone != null && drone.batteryHealthPct() != null
                ? Math.max(10.0, Math.min(100.0, drone.batteryHealthPct())) : 100.0;
    }

    private double resolveCruiseSpeedMs(CandidateDrone drone) {
        return drone != null && drone.cruiseSpeedMs() != null && drone.cruiseSpeedMs() > 0
                ? drone.cruiseSpeedMs() : DEFAULT_CRUISE_SPEED_MS;
    }

    private double resolveCruisePowerW(CandidateDrone drone) {
        return drone != null && drone.cruisePowerW() != null && drone.cruisePowerW() > 0
                ? drone.cruisePowerW() : DEFAULT_CRUISE_POWER_W;
    }

    private double resolveHoverPowerW(CandidateDrone drone) {
        return drone != null && drone.hoverPowerW() != null && drone.hoverPowerW() > 0
                ? drone.hoverPowerW() : DEFAULT_HOVER_POWER_W;
    }

    private double resolveMaxPayloadKg(CandidateDrone drone) {
        return drone != null && drone.maxPayloadKg() != null && drone.maxPayloadKg() > 0
                ? drone.maxPayloadKg() : DEFAULT_MAX_PAYLOAD_KG;
    }

    private static String fmt1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
