package com.utm.fleet.api.viewmodel.config;

public record FleetConfigPutVm(
        String name,
        String description,
        ScoringWeightsVm weights,
        FleetThresholdsVm thresholds
) {
}
