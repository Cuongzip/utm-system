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

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
        int count = drones.size();
        if (count == 0) {
            return List.of();
        }
        double effectiveAvgHours = fleetAverageFlightHours > 0 ? fleetAverageFlightHours : 150.0;
        ScoringWeights effectiveWeights = weights != null ? weights : ScoringWeights.balancedDefault();
        Map<String, Double> hubDistances = computeHubDistances(requirements, hubMap);
        String[] requiredCaps = requirements != null
                ? ScoringSupport.normalizeCapabilitiesToArray(requirements.requiredCapabilities())
                : ScoringSupport.EMPTY_STRINGS;
        boolean hasReserved = reservedDroneIds != null && !reservedDroneIds.isEmpty();
        boolean hasOverrides = batteryOverrides != null && !batteryOverrides.isEmpty();
        Instant now = Instant.now();
        long nowEpochSec = now.getEpochSecond();
        int nowNano = now.getNano();
        String[] formattedReqPayload = new String[1];
        Set<String> effectiveReserved = hasReserved ? reservedDroneIds : null;
        double missionDistM = (requirements != null && requirements.estimatedDistanceM() != null
                && requirements.estimatedDistanceM() > 0) ? requirements.estimatedDistanceM() : 0.0;
        String depHubId = requirements != null ? requirements.departureHubId() : null;
        boolean hasHubDistances = !hubDistances.isEmpty();
        ZonedDateTime lastMaint = null;
        double lastMaintScore = 0.0;

        ScoredDroneCandidate[] results = new ScoredDroneCandidate[count];
        for (int i = 0; i < count; i++) {
            DroneCandidateProfile drone = drones.get(i);
            Double liveBatteryPct = hasOverrides ? batteryOverrides.get(drone.id()) : null;
            ZonedDateTime nextMaint = drone.nextMaintenance();
            double maintScore;
            if (nextMaint == null) {
                double health = drone.batteryHealthPct() != null ? drone.batteryHealthPct() : 90.0;
                maintScore = health >= 85.0 ? 85.0 : Math.max(40.0, Math.round(health));
            } else if (nextMaint == lastMaint) {
                maintScore = lastMaintScore;
            } else {
                maintScore = ScoringSupport.maintenanceScoreFromDays(
                        ScoringSupport.daysUntil(nextMaint, nowEpochSec, nowNano));
                lastMaint = nextMaint;
                lastMaintScore = maintScore;
            }
            results[i] = scoreInternal(
                    drone, requirements, depHubId, missionDistM, effectiveWeights,
                    hasHubDistances ? hubDistances : null, requiredCaps, effectiveReserved,
                    liveBatteryPct, effectiveAvgHours, maintScore, formattedReqPayload);
        }
        return Collections.unmodifiableList(Arrays.asList(ScoringSupport.sortByScoreDesc(results)));
    }

    public ScoredDroneCandidate scoreCandidate(
            DroneCandidateProfile drone,
            MissionScoringRequest requirements,
            ScoringWeights weights,
            Map<String, HubProfile> hubMap,
            Double liveBatteryPct,
            double fleetAverageFlightHours) {
        double effectiveAvgHours = fleetAverageFlightHours > 0 ? fleetAverageFlightHours : 150.0;
        ScoringWeights effectiveWeights = weights != null ? weights : ScoringWeights.balancedDefault();
        Map<String, Double> hubDistances = computeHubDistances(requirements, hubMap);
        String[] requiredCaps = requirements != null
                ? ScoringSupport.normalizeCapabilitiesToArray(requirements.requiredCapabilities())
                : ScoringSupport.EMPTY_STRINGS;
        Instant now = Instant.now();
        double missionDistM = (requirements != null && requirements.estimatedDistanceM() != null
                && requirements.estimatedDistanceM() > 0) ? requirements.estimatedDistanceM() : 0.0;
        String depHubId = requirements != null ? requirements.departureHubId() : null;
        double maintScore = calculateMaintenanceScore(drone, now.getEpochSecond(), now.getNano());
        return scoreInternal(
                drone, requirements, depHubId, missionDistM, effectiveWeights,
                hubDistances.isEmpty() ? null : hubDistances, requiredCaps, null,
                liveBatteryPct, effectiveAvgHours, maintScore, null);
    }

    public Map<String, Double> computeHubDistances(MissionScoringRequest req, Map<String, HubProfile> hubMap) {
        if (req == null || hubMap == null || hubMap.isEmpty()) {
            return new HashMap<>(0);
        }
        Map<String, Double> distances = HashMap.newHashMap(hubMap.size());
        String depHubId = req.departureHubId();
        Double depLat = req.departureLatitude();
        Double depLon = req.departureLongitude();
        for (Map.Entry<String, HubProfile> entry : hubMap.entrySet()) {
            String hubId = entry.getKey();
            HubProfile hub = entry.getValue();
            if (hubId == null || hub == null) {
                continue;
            }
            if (hubId.equals(depHubId)) {
                distances.put(hubId, 0.0);
            } else if (hub.latitude() != null && hub.longitude() != null && depLat != null && depLon != null) {
                distances.put(hubId, GeoMath.haversineMeters(hub.latitude(), hub.longitude(), depLat, depLon));
            }
        }
        return distances;
    }

    public Set<String> normalizeCapabilities(List<String> capabilities) {
        if (capabilities == null || capabilities.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = HashSet.newHashSet(capabilities.size());
        for (int i = 0, n = capabilities.size(); i < n; i++) {
            String c = capabilities.get(i);
            if (c != null && !c.isBlank()) {
                normalized.add(ScoringSupport.normalizeSingle(c));
            }
        }
        return normalized;
    }

    public IneligibilityReason checkStaticIneligibility(
            DroneCandidateProfile drone, MissionScoringRequest req, Map<String, Double> hubDistances,
            Set<String> normalizedRequiredCaps, Set<String> reservedDroneIds) {
        String[] requiredCaps = (normalizedRequiredCaps == null || normalizedRequiredCaps.isEmpty())
                ? ScoringSupport.EMPTY_STRINGS
                : normalizedRequiredCaps.toArray(String[]::new);
        String hubId = drone.effectiveHubId();
        boolean hasHub = hubId != null && !hubId.isBlank();
        Double cachedFerryDistM = (hasHub && req != null && hubDistances != null && !hubDistances.isEmpty()
                && !hubId.equals(req.departureHubId()))
                ? hubDistances.get(hubId)
                : null;
        return checkStaticIneligibilityInternal(
                drone, req, hubId, hasHub, cachedFerryDistM, requiredCaps, reservedDroneIds, null);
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
        return ScoringSupport.validateWeights(w);
    }

    public int[] countDroneStatuses(List<DroneCandidateProfile> drones) {
        return ScoringSupport.countDroneStatuses(drones);
    }

    public double calculateAverageFlightHours(List<DroneCandidateProfile> drones) {
        if (drones == null || drones.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        int n = drones.size();
        for (int i = 0; i < n; i++) {
            Double hours = drones.get(i).totalFlightHours();
            if (hours != null) {
                total += hours;
            }
        }
        return Math.round((total / n) * 100.0) / 100.0;
    }

    public int calculateFleetHealth(List<DroneCandidateProfile> drones, ZonedDateTime now) {
        if (drones == null || drones.isEmpty()) {
            return 100;
        }
        double sum = 0.0;
        int n = drones.size();
        for (int i = 0; i < n; i++) {
            DroneCandidateProfile d = drones.get(i);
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
        return (int) Math.round(sum / n);
    }

    private ScoredDroneCandidate scoreInternal(
            DroneCandidateProfile drone, MissionScoringRequest requirements, String depHubId, double missionDistM,
            ScoringWeights w, Map<String, Double> hubDistances, String[] requiredCaps, Set<String> reservedDroneIds,
            Double liveBatteryPct, double fleetAverageFlightHours, double maintenance, String[] formattedReqPayload) {
        String droneHubId = drone.effectiveHubId();
        boolean hasHub = droneHubId != null && !droneHubId.isBlank();
        boolean atDepartureHub = hasHub && droneHubId.equals(depHubId);
        Double cachedFerryDistM = (hasHub && !atDepartureHub && hubDistances != null)
                ? hubDistances.get(droneHubId)
                : null;
        IneligibilityReason ineligibility = checkStaticIneligibilityInternal(
                drone, requirements, droneHubId, hasHub, cachedFerryDistM,
                requiredCaps, reservedDroneIds, formattedReqPayload);
        if (ineligibility != null) {
            return new ScoredDroneCandidate(drone, DroneScoreBreakdown.ZERO, 0.0, false, ineligibility);
        }
        double ferryDistM = atDepartureHub ? 0.0 : (cachedFerryDistM != null ? cachedFerryDistM : 0.0);
        double proximity = calculateProximityScore(drone, atDepartureHub, cachedFerryDistM);
        double battery = calculateBatteryScore(drone, requirements, ferryDistM, missionDistM, liveBatteryPct);
        double capability = calculateCapabilityScoreVerified(drone, requirements);
        double utilization = calculateUtilizationScore(drone, fleetAverageFlightHours);
        DroneScoreBreakdown scores = new DroneScoreBreakdown(proximity, battery, capability, utilization, maintenance);
        double finalScore = round2(
                proximity * w.proximity() + battery * w.battery() + capability * w.capability()
                        + utilization * w.utilization() + maintenance * w.maintenance());
        if (battery <= 0 || capability <= 0) {
            IneligibilityReason reason = battery <= 0
                    ? ScoringSupport.REASON_BATTERY : ScoringSupport.REASON_CAPABILITIES;
            return new ScoredDroneCandidate(drone, scores, 0.0, false, reason);
        }
        return new ScoredDroneCandidate(drone, scores, finalScore, true, null);
    }

    private IneligibilityReason checkStaticIneligibilityInternal(
            DroneCandidateProfile drone, MissionScoringRequest req, String hubId, boolean hasHub,
            Double cachedFerryDistM, String[] requiredCaps, Set<String> reservedDroneIds,
            String[] formattedReqPayload) {
        if (!ScoringSupport.isAvailableOrStandby(drone.status())) {
            return ScoringSupport.statusReason(drone.status());
        }
        if (reservedDroneIds != null && drone.id() != null && reservedDroneIds.contains(drone.id())) {
            return ScoringSupport.REASON_REBALANCING;
        }
        if (!hasHub) {
            return ScoringSupport.REASON_NO_HUB;
        }
        Double reqPayload = req.requiredPayloadKg();
        if (reqPayload != null && reqPayload > 0) {
            double maxPayload = drone.maxPayloadKg() != null ? drone.maxPayloadKg() : 0.0;
            if (maxPayload < reqPayload) {
                return ScoringSupport.payloadReason(maxPayload, reqPayload, formattedReqPayload);
            }
        }
        double ferryDistM = hubId.equals(req.departureHubId())
                ? 0.0 : (cachedFerryDistM != null ? cachedFerryDistM : 0.0);
        double missionDistM = req.estimatedDistanceM() != null && req.estimatedDistanceM() > 0
                ? req.estimatedDistanceM() : 0.0;
        double totalDistM = ferryDistM + missionDistM;
        Double maxRangeM = drone.maxRangeM();
        if (totalDistM > 0 && maxRangeM != null && maxRangeM > 0 && maxRangeM < totalDistM) {
            return ScoringSupport.rangeReason(maxRangeM, totalDistM);
        }
        if (requiredCaps.length > 0 && !ScoringSupport.hasAllRequiredCapabilities(drone.capabilities(), requiredCaps)) {
            return ScoringSupport.REASON_CAPABILITIES;
        }
        return null;
    }

    private static double calculateProximityScore(
            DroneCandidateProfile drone, boolean atDepartureHub, Double cachedFerryDistM) {
        if (atDepartureHub) {
            return 100.0;
        }
        if (cachedFerryDistM == null) {
            return 50.0;
        }
        double maxRange = drone.maxRangeM() != null && drone.maxRangeM() > 0 ? drone.maxRangeM() : 50000.0;
        return Math.round(Math.max(0.0, 100.0 - (cachedFerryDistM / maxRange) * 100.0));
    }

    private double calculateBatteryScore(
            DroneCandidateProfile drone, MissionScoringRequest req, double ferryDistM,
            double missionDistM, Double liveBatteryPct) {
        double requiredBattery = estimateRequiredBatteryPct(
                drone, ferryDistM, missionDistM, req.estimatedDurationSec(), req.requiredPayloadKg());
        double currentBattery = liveBatteryPct != null ? liveBatteryPct : UNKNOWN_LIVE_SOC_PCT;
        if (currentBattery < requiredBattery) {
            return 0.0;
        }
        double maxExcess = Math.max(1.0, 100.0 - requiredBattery);
        return Math.round(Math.min(100.0, ((currentBattery - requiredBattery) / maxExcess) * 100.0));
    }

    private static double calculateCapabilityScoreVerified(DroneCandidateProfile drone, MissionScoringRequest req) {
        double score = 100.0;
        Double reqPayload = req.requiredPayloadKg();
        Double maxPayload = drone.maxPayloadKg();
        if (reqPayload != null && reqPayload > 0 && maxPayload != null) {
            double ratio = maxPayload / reqPayload;
            if (ratio < 1.0) {
                return 0.0;
            }
            if (ratio > 2.0) {
                score -= 10.0;
            }
        }
        return Math.round(score);
    }

    private static double calculateUtilizationScore(DroneCandidateProfile drone, double fleetAvgHours) {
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

    private static double calculateMaintenanceScore(
            DroneCandidateProfile drone, long nowEpochSec, int nowNano) {
        ZonedDateTime nextMaint = drone.nextMaintenance();
        if (nextMaint == null) {
            double health = drone.batteryHealthPct() != null ? drone.batteryHealthPct() : 90.0;
            return health >= 85.0 ? 85.0 : Math.max(40.0, Math.round(health));
        }
        return ScoringSupport.maintenanceScoreFromDays(ScoringSupport.daysUntil(nextMaint, nowEpochSec, nowNano));
    }

    private static double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}
