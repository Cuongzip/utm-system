package com.utm.mission.domain.model;

import java.util.Map;

public record MissionDroneScore(
        String droneId,
        String registrationNumber,
        String manufacturer,
        String model,
        Double maxPayloadKg,
        Double batteryCapacityWh,
        Double estimatedEnergyWh,
        Double estimatedRemainingBatteryPct,
        boolean eligible,
        String ineligibilityReason,
        String ineligibilityCode,
        Map<String, Object> ineligibilityParams,
        Double finalScore
) {
}
