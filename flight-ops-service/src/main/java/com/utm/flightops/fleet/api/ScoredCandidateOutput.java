package com.utm.flightops.fleet.api;

import java.util.Map;

public record ScoredCandidateOutput(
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
