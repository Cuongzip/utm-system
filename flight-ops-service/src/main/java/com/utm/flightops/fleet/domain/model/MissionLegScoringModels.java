package com.utm.flightops.fleet.domain.model;

import java.util.List;
import java.util.Map;

public final class MissionLegScoringModels {

    private MissionLegScoringModels() {
    }

    public record CandidateDrone(
            String id,
            String registrationNumber,
            String manufacturer,
            String model,
            String homeHubId,
            String currentHubId,
            Double batteryCapacityWh,
            Double currentBatteryPct,
            Double maxPayloadKg,
            Double hoverPowerW,
            Double cruisePowerW,
            Double cruiseSpeedMs,
            Double batteryHealthPct,
            Double totalFlightHours,
            List<String> capabilities
    ) {
    }

    public record LegSpec(
            int legIndex,
            String departureHubId,
            String arrivalHubId,
            double distanceMeters,
            double totalHoverSeconds,
            double payloadWeightKg,
            boolean resetsBatteryAfterLeg
    ) {
    }

    public record LegScoreResult(
            String droneId,
            String registrationNumber,
            String manufacturer,
            String model,
            double maxPayloadKg,
            double batteryCapacityWh,
            double estimatedEnergyWh,
            double estimatedRemainingBatteryPct,
            boolean eligible,
            String ineligibilityReason,
            String ineligibilityCode,
            Map<String, Object> ineligibilityParams,
            double finalScore
    ) {
    }
}
