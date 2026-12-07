package com.utm.fleet.service;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.fleet.viewmodel.assignment.AlternativeDroneVm;
import com.utm.fleet.viewmodel.assignment.DroneScoreVm;
import com.utm.fleet.viewmodel.client.DroneClientVm;
import com.utm.fleet.viewmodel.client.HubClientVm;
import com.utm.fleet.viewmodel.config.ScoringWeightsVm;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class ScoringEngineService {

    private static final double EARTH_RADIUS_M = 6371000.0;
    static final double RESERVE_FRACTION = 0.20;
    private static final double DEFAULT_BATTERY_CAPACITY_WH = 500.0;
    private static final double DEFAULT_CRUISE_POWER_W = 200.0;
    private static final double DEFAULT_HOVER_POWER_W = 250.0;
    private static final double DEFAULT_CRUISE_SPEED_MS = 12.0;
    private static final double DEFAULT_MAX_PAYLOAD_KG = 5.0;
    private static final double K_PAYLOAD = 0.50;
    private static final double CLIMB_SURCHARGE = 0.15;
    private static final double DEFAULT_HOVER_TIME_S = 60.0;
    static final double UNKNOWN_LIVE_SOC_PCT = 50.0;

    public record MissionRequirements(
            String departureHubId,
            Double departureLatitude,
            Double departureLongitude,
            Double estimatedDistanceM,
            Integer estimatedDurationSec,
            Double requiredPayloadKg,
            List<String> requiredCapabilities
    ) {
    }

    public record ScoredDrone(
            DroneClientVm drone,
            DroneScoreVm scores,
            double finalScore,
            boolean eligible,
            String ineligibilityReason,
            LocalizedMessageVm ineligibilityMessage
    ) {
        public ScoredDrone(
                DroneClientVm drone,
                DroneScoreVm scores,
                double finalScore,
                boolean eligible,
                String ineligibilityReason
        ) {
            this(drone, scores, finalScore, eligible, ineligibilityReason, null);
        }
    }

    public List<ScoredDrone> scoreDrones(
            List<DroneClientVm> drones,
            MissionRequirements requirements,
            ScoringWeightsVm weights,
            Map<String, HubClientVm> hubMap,
            Map<String, Double> batteryOverrides,
            double fleetAverageFlightHours) {
        return scoreDrones(drones, requirements, weights, hubMap, batteryOverrides, fleetAverageFlightHours, Set.of());
    }

    public List<ScoredDrone> scoreDrones(
            List<DroneClientVm> drones,
            MissionRequirements requirements,
            ScoringWeightsVm weights,
            Map<String, HubClientVm> hubMap,
            Map<String, Double> batteryOverrides,
            double fleetAverageFlightHours,
            Set<String> reservedDroneIds) {
        double effectiveAvgHours = fleetAverageFlightHours > 0 ? fleetAverageFlightHours : 150.0;
        Map<String, Double> hubDistances = computeHubDistances(requirements, hubMap);
        Set<String> normalizedRequiredCaps = normalizeCapabilities(
                requirements != null ? requirements.requiredCapabilities() : null);
        return drones.stream()
                .map(d -> scoreDroneInternal(
                        d, requirements, weights, hubDistances, normalizedRequiredCaps, reservedDroneIds,
                        batteryOverrides != null ? batteryOverrides.get(d.id()) : null, effectiveAvgHours))
                .sorted(Comparator.comparingDouble(ScoredDrone::finalScore).reversed())
                .toList();
    }

    public ScoredDrone scoreDrone(
            DroneClientVm drone,
            MissionRequirements requirements,
            ScoringWeightsVm weights,
            Map<String, HubClientVm> hubMap,
            Double liveBatteryPct,
            double fleetAverageFlightHours) {
        double effectiveAvgHours = fleetAverageFlightHours > 0 ? fleetAverageFlightHours : 150.0;
        Map<String, Double> hubDistances = computeHubDistances(requirements, hubMap);
        Set<String> normalizedRequiredCaps = normalizeCapabilities(
                requirements != null ? requirements.requiredCapabilities() : null);
        return scoreDroneInternal(
                drone, requirements, weights, hubDistances, normalizedRequiredCaps, Set.of(),
                liveBatteryPct, effectiveAvgHours);
    }

    Map<String, Double> computeHubDistances(MissionRequirements req, Map<String, HubClientVm> hubMap) {
        Map<String, Double> distances = new HashMap<>();
        if (req == null || hubMap == null || hubMap.isEmpty()) {
            return distances;
        }
        for (Map.Entry<String, HubClientVm> entry : hubMap.entrySet()) {
            String hubId = entry.getKey();
            HubClientVm hub = entry.getValue();
            if (hubId == null || hub == null) {
                continue;
            }
            if (hubId.equals(req.departureHubId())) {
                distances.put(hubId, 0.0);
            } else if (hub.latitude() != null && hub.longitude() != null
                    && req.departureLatitude() != null && req.departureLongitude() != null) {
                distances.put(hubId, haversineMeters(
                        hub.latitude(), hub.longitude(),
                        req.departureLatitude(), req.departureLongitude()));
            }
        }
        return distances;
    }

    Set<String> normalizeCapabilities(List<String> capabilities) {
        if (capabilities == null || capabilities.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new HashSet<>(capabilities.size());
        for (String c : capabilities) {
            if (c != null && !c.isBlank()) {
                normalized.add(c.trim().toLowerCase(Locale.ROOT));
            }
        }
        return normalized;
    }

    private ScoredDrone scoreDroneInternal(
            DroneClientVm drone,
            MissionRequirements requirements,
            ScoringWeightsVm weights,
            Map<String, Double> hubDistances,
            Set<String> normalizedRequiredCaps,
            Set<String> reservedDroneIds,
            Double liveBatteryPct,
            double fleetAverageFlightHours) {
        LocalizedMessageVm ineligibility = checkStaticIneligibility(
                drone, requirements, hubDistances, normalizedRequiredCaps, reservedDroneIds);
        if (ineligibility != null) {
            return new ScoredDrone(
                    drone, new DroneScoreVm(0, 0, 0, 0, 0), 0.0, false,
                    ineligibility.defaultMessage(), ineligibility);
        }
        String droneHubId = effectiveHubId(drone);
        Double cachedFerryDistM = hubDistances != null ? hubDistances.get(droneHubId) : null;
        double ferryDistM = resolveFerryDistanceMeters(droneHubId, requirements, hubDistances);
        double proximity = calculateProximityScore(drone, requirements, droneHubId, cachedFerryDistM);
        double battery = calculateBatteryScore(drone, requirements, ferryDistM, liveBatteryPct);
        double capability = calculateCapabilityScore(drone, requirements, normalizedRequiredCaps);
        double utilization = calculateUtilizationScore(drone, fleetAverageFlightHours);
        double maintenance = calculateMaintenanceScore(drone);
        DroneScoreVm scores = new DroneScoreVm(proximity, battery, capability, utilization, maintenance);
        ScoringWeightsVm w = weights != null ? weights : ScoringWeightsVm.balancedDefault();
        double finalScore = round2(
                proximity * w.proximity() + battery * w.battery() + capability * w.capability()
                        + utilization * w.utilization() + maintenance * w.maintenance());
        if (battery <= 0 || capability <= 0) {
            LocalizedMessageVm msg = battery <= 0
                    ? new LocalizedMessageVm("FLEET_INELIGIBLE_BATTERY", "Insufficient battery level for mission reserve")
                    : new LocalizedMessageVm("FLEET_INELIGIBLE_CAPABILITIES", "Missing required drone capabilities");
            return new ScoredDrone(drone, scores, 0.0, false, msg.defaultMessage(), msg);
        }
        return new ScoredDrone(drone, scores, finalScore, true, null, null);
    }

    public List<AlternativeDroneVm> formatAlternatives(List<ScoredDrone> scored, int topN) {
        return scored.stream()
                .limit(Math.max(0, topN))
                .map(sd -> new AlternativeDroneVm(
                        sd.drone().id(),
                        sd.drone().registrationNumber(),
                        sd.finalScore(),
                        sd.scores(),
                        sd.ineligibilityReason(),
                        sd.ineligibilityMessage()))
                .toList();
    }

    LocalizedMessageVm checkStaticIneligibility(
            DroneClientVm drone, MissionRequirements req, Map<String, Double> hubDistances,
            Set<String> normalizedRequiredCaps, Set<String> reservedDroneIds) {
        String status = drone.status() != null ? drone.status().toLowerCase(Locale.ROOT) : "";
        if (!"available".equals(status) && !"standby".equals(status)) {
            String rawStatus = drone.status() != null ? drone.status() : "";
            return new LocalizedMessageVm("FLEET_INELIGIBLE_STATUS", Map.of("status", rawStatus), "Drone status is " + rawStatus);
        }
        if (reservedDroneIds != null && drone.id() != null && reservedDroneIds.contains(drone.id())) {
            return new LocalizedMessageVm("FLEET_INELIGIBLE_REBALANCING", "Drone is reserved for a rebalancing task");
        }
        String hubId = effectiveHubId(drone);
        if (hubId == null || hubId.isBlank()) {
            return new LocalizedMessageVm("FLEET_INELIGIBLE_NO_HUB", "Drone is not stationed at a hub");
        }
        if (req.requiredPayloadKg() != null && req.requiredPayloadKg() > 0) {
            double maxPayload = drone.maxPayloadKg() != null ? drone.maxPayloadKg() : 0.0;
            if (maxPayload < req.requiredPayloadKg()) {
                String msg = String.format(Locale.US, "Insufficient payload capacity (%.2fkg < %.2fkg)", maxPayload, req.requiredPayloadKg());
                return new LocalizedMessageVm("FLEET_INELIGIBLE_PAYLOAD", Map.of("maxPayloadKg", String.format(Locale.US, "%.2f", maxPayload), "requiredPayloadKg", String.format(Locale.US, "%.2f", req.requiredPayloadKg())), msg);
            }
        }
        double ferryDistM = resolveFerryDistanceMeters(hubId, req, hubDistances);
        double missionDistM = req.estimatedDistanceM() != null && req.estimatedDistanceM() > 0 ? req.estimatedDistanceM() : 0.0;
        double totalDistM = ferryDistM + missionDistM;
        if (totalDistM > 0 && drone.maxRangeM() != null && drone.maxRangeM() > 0 && drone.maxRangeM() < totalDistM) {
            String msg = String.format(Locale.US, "Insufficient range (%.0fm < %.0fm)", drone.maxRangeM(), totalDistM);
            return new LocalizedMessageVm("FLEET_INELIGIBLE_RANGE", Map.of("maxRangeM", String.format(Locale.US, "%.0f", drone.maxRangeM()), "requiredRangeM", String.format(Locale.US, "%.0f", totalDistM)), msg);
        }
        if (normalizedRequiredCaps != null && !normalizedRequiredCaps.isEmpty() && !hasAllRequiredCapabilities(drone, normalizedRequiredCaps)) {
            return new LocalizedMessageVm("FLEET_INELIGIBLE_CAPABILITIES", "Missing required drone capabilities");
        }
        return null;
    }

    private double resolveFerryDistanceMeters(String droneHubId, MissionRequirements req, Map<String, Double> hubDistances) {
        if (droneHubId != null && droneHubId.equals(req.departureHubId())) { return 0.0; }
        if (droneHubId != null && hubDistances != null && hubDistances.containsKey(droneHubId)) { return hubDistances.get(droneHubId); }
        return 0.0;
    }

    private double calculateProximityScore(DroneClientVm drone, MissionRequirements req, String droneHubId, Double cachedFerryDistM) {
        if (droneHubId != null && droneHubId.equals(req.departureHubId())) { return 100.0; }
        if (cachedFerryDistM == null) { return 50.0; }
        double maxRange = drone.maxRangeM() != null && drone.maxRangeM() > 0 ? drone.maxRangeM() : 50000.0;
        return Math.round(Math.max(0.0, 100.0 - (cachedFerryDistM / maxRange) * 100.0));
    }

    private double calculateBatteryScore(DroneClientVm drone, MissionRequirements req, double ferryDistM, Double liveBatteryPct) {
        double missionDistM = req.estimatedDistanceM() != null && req.estimatedDistanceM() > 0 ? req.estimatedDistanceM() : 0.0;
        double requiredBattery = estimateRequiredBatteryPct(drone, ferryDistM, missionDistM, req.estimatedDurationSec(), req.requiredPayloadKg());
        double currentBattery = liveBatteryPct != null ? liveBatteryPct : UNKNOWN_LIVE_SOC_PCT;
        if (currentBattery < requiredBattery) { return 0.0; }
        double maxExcess = Math.max(1.0, 100.0 - requiredBattery);
        return Math.round(Math.min(100.0, ((currentBattery - requiredBattery) / maxExcess) * 100.0));
    }

    double estimateRequiredBatteryPct(DroneClientVm drone, double ferryDistM, double missionDistM, Integer estimatedDurationSec, Double requiredPayloadKg) {
        double ferryWh = 0.0;
        if (ferryDistM > 0.0) {
            double ferryCruiseWh = DEFAULT_CRUISE_POWER_W * ((ferryDistM / DEFAULT_CRUISE_SPEED_MS) / 3600.0);
            double ferryHoverWh = DEFAULT_HOVER_POWER_W * (DEFAULT_HOVER_TIME_S / 3600.0);
            ferryWh = (ferryCruiseWh + ferryHoverWh) * (1.0 + CLIMB_SURCHARGE);
        }
        double missionWh = 0.0;
        if (missionDistM > 0.0 || (estimatedDurationSec != null && estimatedDurationSec > 0)) {
            double payloadKg = requiredPayloadKg != null ? Math.max(0.0, requiredPayloadKg) : 0.0;
            double maxPayload = drone.maxPayloadKg() != null && drone.maxPayloadKg() > 0 ? drone.maxPayloadKg() : DEFAULT_MAX_PAYLOAD_KG;
            double payloadFactor = 1.0 + K_PAYLOAD * (payloadKg / maxPayload);
            double cruiseTimeS = missionDistM > 0.0 ? (missionDistM / DEFAULT_CRUISE_SPEED_MS) : estimatedDurationSec;
            double hoverTimeS = (estimatedDurationSec != null && estimatedDurationSec > cruiseTimeS) ? Math.max(DEFAULT_HOVER_TIME_S, estimatedDurationSec - cruiseTimeS) : DEFAULT_HOVER_TIME_S;
            missionWh = (DEFAULT_CRUISE_POWER_W * (cruiseTimeS / 3600.0) * payloadFactor + DEFAULT_HOVER_POWER_W * (hoverTimeS / 3600.0) * payloadFactor) * (1.0 + CLIMB_SURCHARGE);
        }
        double sohFraction = (drone.batteryHealthPct() != null && drone.batteryHealthPct() > 0) ? Math.min(1.0, drone.batteryHealthPct() / 100.0) : 1.0;
        double effectivePackWh = DEFAULT_BATTERY_CAPACITY_WH * sohFraction;
        return (((ferryWh + missionWh) / effectivePackWh) * 100.0) + (RESERVE_FRACTION * 100.0);
    }

    double estimateFerryBatteryPct(DroneClientVm drone, double ferryDistM) {
        return estimateRequiredBatteryPct(drone, ferryDistM, 0.0, null, 0.0);
    }

    private boolean hasAllRequiredCapabilities(DroneClientVm drone, Set<String> normalizedRequiredCaps) {
        if (normalizedRequiredCaps.isEmpty()) { return true; }
        if (drone.capabilities() == null || drone.capabilities().isEmpty()) { return false; }
        Set<String> have = new HashSet<>(drone.capabilities().size());
        for (String c : drone.capabilities()) { if (c != null && !c.isBlank()) { have.add(c.trim().toLowerCase(Locale.ROOT)); } }
        int matched = 0;
        for (String required : normalizedRequiredCaps) { if (have.contains(required)) { matched++; } }
        return matched == normalizedRequiredCaps.size();
    }

    private double calculateCapabilityScore(DroneClientVm drone, MissionRequirements req, Set<String> normalizedRequiredCaps) {
        double score = 100.0;
        if (req.requiredPayloadKg() != null && req.requiredPayloadKg() > 0 && drone.maxPayloadKg() != null) {
            double ratio = drone.maxPayloadKg() / req.requiredPayloadKg();
            if (ratio < 1.0) { return 0.0; }
            if (ratio > 2.0) { score -= 10.0; }
        }
        if (normalizedRequiredCaps != null && !normalizedRequiredCaps.isEmpty() && !hasAllRequiredCapabilities(drone, normalizedRequiredCaps)) { return 0.0; }
        return Math.round(score);
    }

    private double calculateUtilizationScore(DroneClientVm drone, double fleetAvgHours) {
        double hours = drone.totalFlightHours() != null ? drone.totalFlightHours() : 0.0;
        double ratio = hours / Math.max(1.0, fleetAvgHours);
        if (ratio <= 0.5) {
            return 100.0;
        }
        if (ratio >= 1.5) {
            return 0.0;
        }
        return Math.round(Math.max(0.0, Math.min(100.0, 100.0 - ((ratio - 0.5) * 100.0))));
    }

    private double calculateMaintenanceScore(DroneClientVm drone) {
        if (drone.nextMaintenance() == null) {
            double health = drone.batteryHealthPct() != null ? drone.batteryHealthPct() : 90.0;
            return health >= 85.0 ? 85.0 : Math.max(40.0, Math.round(health));
        }
        long daysUntil = Duration.between(ZonedDateTime.now(), drone.nextMaintenance()).toDays();
        if (daysUntil < 0) {
            return 0.0;
        }
        if (daysUntil < 3) {
            return 20.0;
        }
        if (daysUntil < 7) {
            return 50.0;
        }
        if (daysUntil < 14) {
            return 70.0;
        }
        if (daysUntil < 30) {
            return 90.0;
        }
        return 100.0;
    }

    private String effectiveHubId(DroneClientVm drone) {
        if (drone.currentHubId() != null && !drone.currentHubId().isBlank()) {
            return drone.currentHubId();
        }
        return drone.homeHubId();
    }

    double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    private double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}
