package com.utm.fleet.viewmodel.config;

public record FleetConfigPutVm(
        String name,
        String description,
        ScoringWeightsVm weights,
        FleetThresholdsVm thresholds
) {
}
