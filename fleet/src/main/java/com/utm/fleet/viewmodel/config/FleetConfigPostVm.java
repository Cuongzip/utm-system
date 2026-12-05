package com.utm.fleet.viewmodel.config;

public record FleetConfigPostVm(
        String name,
        String description,
        ScoringWeightsVm weights,
        FleetThresholdsVm thresholds
) {
}
