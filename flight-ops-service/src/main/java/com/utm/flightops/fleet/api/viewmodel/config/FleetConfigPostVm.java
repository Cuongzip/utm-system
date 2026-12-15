package com.utm.flightops.fleet.api.viewmodel.config;

public record FleetConfigPostVm(
        String name,
        String description,
        ScoringWeightsVm weights,
        FleetThresholdsVm thresholds
) {
}
