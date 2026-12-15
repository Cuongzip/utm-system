package com.utm.flightops.fleet.api.viewmodel.config;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FleetThresholdsVm(
        int minDronesPerHub,
        int maxIdleTimeMinutes,
        int rebalanceCooldownMinutes,
        int minDonorReserve,
        int maxConcurrentRepositions,
        int minBatteryForReposition,
        Integer quietHoursStart,
        Integer quietHoursEnd,
        boolean quietHoursOnly
) {
    @JsonCreator
    public static FleetThresholdsVm of(
            @JsonProperty("minDronesPerHub") Integer minDronesPerHub,
            @JsonProperty("maxIdleTimeMinutes") Integer maxIdleTimeMinutes,
            @JsonProperty("rebalanceCooldownMinutes") Integer rebalanceCooldownMinutes,
            @JsonProperty("minDonorReserve") Integer minDonorReserve,
            @JsonProperty("maxConcurrentRepositions") Integer maxConcurrentRepositions,
            @JsonProperty("minBatteryForReposition") Integer minBatteryForReposition,
            @JsonProperty("quietHoursStart") Integer quietHoursStart,
            @JsonProperty("quietHoursEnd") Integer quietHoursEnd,
            @JsonProperty("quietHoursOnly") Boolean quietHoursOnly
    ) {
        FleetThresholdsVm d = balancedDefault();
        return new FleetThresholdsVm(
                minDronesPerHub != null ? minDronesPerHub : d.minDronesPerHub(),
                maxIdleTimeMinutes != null ? maxIdleTimeMinutes : d.maxIdleTimeMinutes(),
                rebalanceCooldownMinutes != null ? rebalanceCooldownMinutes : d.rebalanceCooldownMinutes(),
                minDonorReserve != null ? minDonorReserve : d.minDonorReserve(),
                maxConcurrentRepositions != null ? maxConcurrentRepositions : d.maxConcurrentRepositions(),
                minBatteryForReposition != null ? minBatteryForReposition : d.minBatteryForReposition(),
                quietHoursStart != null ? quietHoursStart : d.quietHoursStart(),
                quietHoursEnd != null ? quietHoursEnd : d.quietHoursEnd(),
                quietHoursOnly != null ? quietHoursOnly : d.quietHoursOnly()
        );
    }

    public static FleetThresholdsVm balancedDefault() {
        return new FleetThresholdsVm(2, 90, 30, 2, 3, 70, null, null, false);
    }
}
