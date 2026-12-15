package com.utm.flightops.fleet.api;

import java.util.List;

public record DroneScoringCandidateInput(
        String id,
        String registrationNumber,
        String manufacturer,
        String model,
        String status,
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
