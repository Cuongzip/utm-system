package com.utm.flightops.fleet.domain.engine;

import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.DroneScoreBreakdown;
import com.utm.flightops.fleet.domain.model.HubProfile;
import com.utm.flightops.fleet.domain.model.IneligibilityReason;
import com.utm.flightops.fleet.domain.model.MissionScoringRequest;
import com.utm.flightops.fleet.domain.model.ScoredDroneCandidate;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.GeoMath;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class UnifiedDroneScoringEngine {

    public static final double RESERVE_FRACTION = EnergyMath.DEFAULT_RESERVE_FRACTION;
    public static final double UNKNOWN_LIVE_SOC_PCT = 50.0;
    private static final double DEFAULT_BATTERY_CAPACITY_WH = 500.0;
    private static final double DEFAULT_CRUISE_POWER_W = 200.0;
    private static final double DEFAULT_HOVER_POWER_W = 250.0;
    private static final double DEFAULT_CRUISE_SPEED_MS = 12.0;
    private static final double DEFAULT_MAX_PAYLOAD_KG = 5.0;
    private static final double K_PAYLOAD = 0.50;
    private static final double CLIMB_SURCHARGE = 0.15;
    private static final double DEFAULT_HOVER_TIME_S = 60.0;

    public List<ScoredDroneCandidate> scoreCandidates(
            List<DroneCandidateProfile> drones,
            MissionScoringRequest requirements,
            ScoringWeights weights,
            Map<String, HubProfile> hubMap,
            Map<String, Double> batteryOverrides,
            double fleetAverageFlightHours,
            Set<String> reservedDroneIds) {
        double effectiveAvgHours = fleetAverageFlightHours > 0 ? fleetAverageFlightHours : 150.0;
        Map<String, Double> hubDistances = computeHubDistances(requirements, hubMap);
        Set<String> normalizedRequiredCaps = normalizeCapabilities(
                requirements != null ? requirements.requiredCapabilities() : null);
        return drones.stream()
                .map(d -> scoreInternal(
                        d, requirements, weights, hubDistances, normalizedRequiredCaps, reservedDroneIds,
                        batteryOverrides != null ? batteryOverrides.get(d.id()) : null, effectiveAvgHours))
                .sorted(Comparator.comparingDouble(ScoredDroneCandidate::finalScore).reversed())
                .toList();
    }

    public ScoredDroneCandidate scoreCandidate(
            DroneCandidateProfile drone,
            MissionScoringRequest requirements,
            ScoringWeights weights,
            Map<String, HubProfile> hubMap,
            Double liveBatteryPct,
            double fleetAverageFlightHours) {
        double effectiveAvgHours = fleetAverageFlightHours > 0 ? fleetAverageFlightHours : 150.0;
        Map<String, Double> hubDistances = computeHubDistances(requirements, hubMap);
        Set<String> normalizedRequiredCaps = normalizeCapabilities(
                requirements != null ? requirements.requiredCapabilities() : null);
        return scoreInternal(
                drone, requirements, weights, hubDistances, normalizedRequiredCaps, Set.of(),
                liveBatteryPct, effectiveAvgHours);
    }

    public Map<String, Double> computeHubDistances(MissionScoringRequest req, Map<String, HubProfile> hubMap) {
        Map<String, Double> distances = new HashMap<>();
        if (req == null || hubMap == null || hubMap.isEmpty()) {
            return distances;
        }
        for (Map.Entry<String, HubProfile> entry : hubMap.entrySet()) {
            String hubId = entry.getKey();
            HubProfile hub = entry.getValue();
            if (hubId == null || hub == null) {
                continue;
            }
            if (hubId.equals(req.departureHubId())) {
                distances.put(hubId, 0.0);
            } else if (hub.latitude() != null && hub.longitude() != null
                    && req.departureLatitude() != null && req.departureLongitude() != null) {
                distances.put(hubId, GeoMath.haversineMeters(
                        hub.latitude(), hub.longitude(), req.departureLatitude(), req.departureLongitude()));
            }
        }
        return distances;
    }

    public Set<String> normalizeCapabilities(List<String> capabilities) {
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

    public IneligibilityReason checkStaticIneligibility(
            DroneCandidateProfile drone, MissionScoringRequest req, Map<String, Double> hubDistances,
            Set<String> normalizedRequiredCaps, Set<String> reservedDroneIds) {
        String status = drone.status() != null ? drone.status().toLowerCase(Locale.ROOT) : "";
        if (!"available".equals(status) && !"standby".equals(status)) {
            String rawStatus = drone.status() != null ? drone.status() : "";
            return new IneligibilityReason("FLEET_INELIGIBLE_STATUS", Map.of("status", rawStatus),
                    "Drone status is " + rawStatus);
        }
        if (reservedDroneIds != null && drone.id() != null && reservedDroneIds.contains(drone.id())) {
            return new IneligibilityReason("FLEET_INELIGIBLE_REBALANCING", "Drone is reserved for a rebalancing task");
        }
        String hubId = drone.effectiveHubId();
        if (hubId == null || hubId.isBlank()) {
            return new IneligibilityReason("FLEET_INELIGIBLE_NO_HUB", "Drone is not stationed at a hub");
        }
        if (req.requiredPayloadKg() != null && req.requiredPayloadKg() > 0) {
            double maxPayload = drone.maxPayloadKg() != null ? drone.maxPayloadKg() : 0.0;
            if (maxPayload < req.requiredPayloadKg()) {
                String msg = String.format(Locale.US, "Insufficient payload capacity (%.2fkg < %.2fkg)",
                        maxPayload, req.requiredPayloadKg());
                return new IneligibilityReason(
                        "FLEET_INELIGIBLE_PAYLOAD",
                        Map.of("maxPayloadKg", String.format(Locale.US, "%.2f", maxPayload),
                                "requiredPayloadKg", String.format(Locale.US, "%.2f", req.requiredPayloadKg())),
                        msg);
            }
        }
        double ferryDistM = resolveFerryDistanceMeters(hubId, req, hubDistances);
        double missionDistM = req.estimatedDistanceM() != null && req.estimatedDistanceM() > 0
                ? req.estimatedDistanceM() : 0.0;
        double totalDistM = ferryDistM + missionDistM;
        if (totalDistM > 0 && drone.maxRangeM() != null && drone.maxRangeM() > 0 && drone.maxRangeM() < totalDistM) {
            String msg = String.format(Locale.US, "Insufficient range (%.0fm < %.0fm)", drone.maxRangeM(), totalDistM);
            return new IneligibilityReason(
                    "FLEET_INELIGIBLE_RANGE",
                    Map.of("maxRangeM", String.format(Locale.US, "%.0f", drone.maxRangeM()),
                            "requiredRangeM", String.format(Locale.US, "%.0f", totalDistM)),
                    msg);
        }
        if (normalizedRequiredCaps != null && !normalizedRequiredCaps.isEmpty()
                && !hasAllRequiredCapabilities(drone, normalizedRequiredCaps)) {
            return new IneligibilityReason("FLEET_INELIGIBLE_CAPABILITIES", "Missing required drone capabilities");
        }
        return null;
    }

    public double estimateRequiredBatteryPct(
            DroneCandidateProfile drone, double ferryDistM, double missionDistM,
            Integer estimatedDurationSec, Double requiredPayloadKg) {
        double ferryWh = 0.0;
        if (ferryDistM > 0.0) {
            double ferryCruiseWh = EnergyMath.cruiseEnergyWh(
                    ferryDistM, DEFAULT_CRUISE_SPEED_MS, DEFAULT_CRUISE_POWER_W, 1.0, 1.0);
            double ferryHoverWh = EnergyMath.hoverEnergyWh(DEFAULT_HOVER_TIME_S, DEFAULT_HOVER_POWER_W, 1.0);
            ferryWh = (ferryCruiseWh + ferryHoverWh) * (1.0 + CLIMB_SURCHARGE);
        }
        double missionWh = 0.0;
        if (missionDistM > 0.0 || (estimatedDurationSec != null && estimatedDurationSec > 0)) {
            double payloadKg = requiredPayloadKg != null ? Math.max(0.0, requiredPayloadKg) : 0.0;
            double maxPayload = drone.maxPayloadKg() != null && drone.maxPayloadKg() > 0
                    ? drone.maxPayloadKg() : DEFAULT_MAX_PAYLOAD_KG;
            double payloadFactor = EnergyMath.payloadFactor(payloadKg, maxPayload, K_PAYLOAD);
            double cruiseTimeS = missionDistM > 0.0 ? (missionDistM / DEFAULT_CRUISE_SPEED_MS) : estimatedDurationSec;
            double hoverTimeS = (estimatedDurationSec != null && estimatedDurationSec > cruiseTimeS)
                    ? Math.max(DEFAULT_HOVER_TIME_S, estimatedDurationSec - cruiseTimeS) : DEFAULT_HOVER_TIME_S;
            double cruiseWh = EnergyMath.cruiseEnergyWh(
                    cruiseTimeS * DEFAULT_CRUISE_SPEED_MS, DEFAULT_CRUISE_SPEED_MS, DEFAULT_CRUISE_POWER_W,
                    payloadFactor, 1.0);
            double hoverWh = EnergyMath.hoverEnergyWh(hoverTimeS, DEFAULT_HOVER_POWER_W, payloadFactor);
            missionWh = (cruiseWh + hoverWh) * (1.0 + CLIMB_SURCHARGE);
        }
        double sohFraction = (drone.batteryHealthPct() != null && drone.batteryHealthPct() > 0)
                ? Math.min(1.0, drone.batteryHealthPct() / 100.0) : 1.0;
        double effectivePackWh = DEFAULT_BATTERY_CAPACITY_WH * sohFraction;
        return (((ferryWh + missionWh) / effectivePackWh) * 100.0) + (RESERVE_FRACTION * 100.0);
    }

    public double estimateFerryBatteryPct(DroneCandidateProfile drone, double ferryDistM) {
        return estimateRequiredBatteryPct(drone, ferryDistM, 0.0, null, 0.0);
    }

    public double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        return GeoMath.haversineMeters(lat1, lon1, lat2, lon2);
    }

    public String validateWeights(ScoringWeights w) {
        double[] values = {w.proximity(), w.battery(), w.capability(), w.utilization(), w.maintenance()};
        double sum = 0.0;
        for (double v : values) {
            if (!Double.isFinite(v) || v < 0.0) {
                return "Scoring weights must be finite and non-negative";
            }
            sum += v;
        }
        if (Math.abs(sum - 1.0) > 0.01) {
            return "Scoring weights must sum to 1.0";
        }
        return null;
    }

    public int[] countDroneStatuses(List<DroneCandidateProfile> drones) {
        int available = 0;
        int busy = 0;
        int charging = 0;
        int maintenance = 0;
        int offline = 0;
        for (DroneCandidateProfile d : drones) {
            String s = d.status() != null ? d.status().toLowerCase(Locale.ROOT) : "";
            switch (s) {
                case "available" -> available++;
                case "in_flight", "flying", "executing", "busy", "standby" -> busy++;
                case "charging" -> charging++;
                case "maintenance" -> maintenance++;
                default -> offline++;
            }
        }
        return new int[]{available, busy, charging, maintenance, offline};
    }

    public double calculateAverageFlightHours(List<DroneCandidateProfile> drones) {
        if (drones == null || drones.isEmpty()) {
            return 0.0;
        }
        double total = drones.stream()
                .mapToDouble(d -> d.totalFlightHours() != null ? d.totalFlightHours() : 0.0)
                .sum();
        return Math.round((total / drones.size()) * 100.0) / 100.0;
    }

    public int calculateFleetHealth(List<DroneCandidateProfile> drones, ZonedDateTime now) {
        if (drones == null || drones.isEmpty()) {
            return 100;
        }
        double sum = 0.0;
        for (DroneCandidateProfile d : drones) {
            double score = d.batteryHealthPct() != null ? d.batteryHealthPct() : 100.0;
            if (d.status() != null && "maintenance".equalsIgnoreCase(d.status())) {
                score -= 50.0;
            }
            if (d.nextMaintenance() != null && d.nextMaintenance().isBefore(now)) {
                score -= 30.0;
            }
            double hoursRatio = (d.totalFlightHours() != null ? d.totalFlightHours() : 0.0) / 500.0;
            if (hoursRatio > 1.0) {
                score -= Math.min(20.0, (hoursRatio - 1.0) * 20.0);
            }
            sum += Math.max(0.0, Math.min(100.0, score));
        }
        return (int) Math.round(sum / drones.size());
    }

    private ScoredDroneCandidate scoreInternal(
            DroneCandidateProfile drone, MissionScoringRequest requirements, ScoringWeights weights,
            Map<String, Double> hubDistances, Set<String> normalizedRequiredCaps, Set<String> reservedDroneIds,
            Double liveBatteryPct, double fleetAverageFlightHours) {
        IneligibilityReason ineligibility = checkStaticIneligibility(
                drone, requirements, hubDistances, normalizedRequiredCaps, reservedDroneIds);
        if (ineligibility != null) {
            return new ScoredDroneCandidate(drone, DroneScoreBreakdown.ZERO, 0.0, false, ineligibility);
        }
        String droneHubId = drone.effectiveHubId();
        Double cachedFerryDistM = hubDistances != null ? hubDistances.get(droneHubId) : null;
        double ferryDistM = resolveFerryDistanceMeters(droneHubId, requirements, hubDistances);
        double proximity = calculateProximityScore(drone, requirements, droneHubId, cachedFerryDistM);
        double battery = calculateBatteryScore(drone, requirements, ferryDistM, liveBatteryPct);
        double capability = calculateCapabilityScore(drone, requirements, normalizedRequiredCaps);
        double utilization = calculateUtilizationScore(drone, fleetAverageFlightHours);
        double maintenance = calculateMaintenanceScore(drone);
        DroneScoreBreakdown scores = new DroneScoreBreakdown(proximity, battery, capability, utilization, maintenance);
        ScoringWeights w = weights != null ? weights : ScoringWeights.balancedDefault();
        double finalScore = round2(
                proximity * w.proximity() + battery * w.battery() + capability * w.capability()
                        + utilization * w.utilization() + maintenance * w.maintenance());
        if (battery <= 0 || capability <= 0) {
            IneligibilityReason reason = battery <= 0
                    ? new IneligibilityReason("FLEET_INELIGIBLE_BATTERY", "Insufficient battery level for mission reserve")
                    : new IneligibilityReason("FLEET_INELIGIBLE_CAPABILITIES", "Missing required drone capabilities");
            return new ScoredDroneCandidate(drone, scores, 0.0, false, reason);
        }
        return new ScoredDroneCandidate(drone, scores, finalScore, true, null);
    }

    private double resolveFerryDistanceMeters(
            String droneHubId, MissionScoringRequest req, Map<String, Double> hubDistances) {
        if (droneHubId != null && droneHubId.equals(req.departureHubId())) return 0.0;
        if (droneHubId != null && hubDistances != null && hubDistances.containsKey(droneHubId)) {
            return hubDistances.get(droneHubId);
        }
        return 0.0;
    }

    private double calculateProximityScore(
            DroneCandidateProfile drone, MissionScoringRequest req, String droneHubId, Double cachedFerryDistM) {
        if (droneHubId != null && droneHubId.equals(req.departureHubId())) return 100.0;
        if (cachedFerryDistM == null) return 50.0;
        double maxRange = drone.maxRangeM() != null && drone.maxRangeM() > 0 ? drone.maxRangeM() : 50000.0;
        return Math.round(Math.max(0.0, 100.0 - (cachedFerryDistM / maxRange) * 100.0));
    }

    private double calculateBatteryScore(
            DroneCandidateProfile drone, MissionScoringRequest req, double ferryDistM, Double liveBatteryPct) {
        double missionDistM = req.estimatedDistanceM() != null && req.estimatedDistanceM() > 0
                ? req.estimatedDistanceM() : 0.0;
        double requiredBattery = estimateRequiredBatteryPct(
                drone, ferryDistM, missionDistM, req.estimatedDurationSec(), req.requiredPayloadKg());
        double currentBattery = liveBatteryPct != null ? liveBatteryPct : UNKNOWN_LIVE_SOC_PCT;
        if (currentBattery < requiredBattery) return 0.0;
        double maxExcess = Math.max(1.0, 100.0 - requiredBattery);
        return Math.round(Math.min(100.0, ((currentBattery - requiredBattery) / maxExcess) * 100.0));
    }

    private boolean hasAllRequiredCapabilities(DroneCandidateProfile drone, Set<String> normalizedRequiredCaps) {
        if (normalizedRequiredCaps.isEmpty()) return true;
        if (drone.capabilities() == null || drone.capabilities().isEmpty()) return false;
        Set<String> have = new HashSet<>(drone.capabilities().size());
        for (String c : drone.capabilities()) {
            if (c != null && !c.isBlank()) have.add(c.trim().toLowerCase(Locale.ROOT));
        }
        for (String required : normalizedRequiredCaps) {
            if (!have.contains(required)) return false;
        }
        return true;
    }

    private double calculateCapabilityScore(
            DroneCandidateProfile drone, MissionScoringRequest req, Set<String> normalizedRequiredCaps) {
        double score = 100.0;
        if (req.requiredPayloadKg() != null && req.requiredPayloadKg() > 0 && drone.maxPayloadKg() != null) {
            double ratio = drone.maxPayloadKg() / req.requiredPayloadKg();
            if (ratio < 1.0) return 0.0;
            if (ratio > 2.0) score -= 10.0;
        }
        if (normalizedRequiredCaps != null && !normalizedRequiredCaps.isEmpty()
                && !hasAllRequiredCapabilities(drone, normalizedRequiredCaps)) {
            return 0.0;
        }
        return Math.round(score);
    }

    private double calculateUtilizationScore(DroneCandidateProfile drone, double fleetAvgHours) {
        double hours = drone.totalFlightHours() != null ? drone.totalFlightHours() : 0.0;
        double ratio = hours / Math.max(1.0, fleetAvgHours);
        if (ratio <= 0.5) return 100.0;
        if (ratio >= 1.5) return 0.0;
        return Math.round(Math.max(0.0, Math.min(100.0, 100.0 - ((ratio - 0.5) * 100.0))));
    }

    private double calculateMaintenanceScore(DroneCandidateProfile drone) {
        if (drone.nextMaintenance() == null) {
            double health = drone.batteryHealthPct() != null ? drone.batteryHealthPct() : 90.0;
            return health >= 85.0 ? 85.0 : Math.max(40.0, Math.round(health));
        }
        long daysUntil = Duration.between(ZonedDateTime.now(), drone.nextMaintenance()).toDays();
        if (daysUntil < 0) return 0.0;
        if (daysUntil < 3) return 20.0;
        if (daysUntil < 7) return 50.0;
        if (daysUntil < 14) return 70.0;
        if (daysUntil < 30) return 90.0;
        return 100.0;
    }

    private double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}
