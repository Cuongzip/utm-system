package com.utm.flightops.mission.domain.model;

import java.util.List;

public record DroneEnergyProfile(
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
        Double maxWindSpeedMs,
        Integer maxFlightTimeMin,
        Double maxRangeM,
        Double emptyWeightKg,
        Integer rechargeTimeMin,
        Double totalFlightHours,
        List<String> capabilities
) {
}
