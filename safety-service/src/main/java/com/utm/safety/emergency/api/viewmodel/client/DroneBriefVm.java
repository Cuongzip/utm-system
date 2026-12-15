package com.utm.safety.emergency.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DroneBriefVm(
        String id,
        Double batteryCapacityWh,
        Double batteryHealthPct,
        Double hoverPowerW,
        Double cruisePowerW,
        Double cruiseSpeedMs,
        Double windToleranceMs,
        Double maxPayload,
        @JsonAlias("batteryLevel") Double currentBatteryPct
) {
}
