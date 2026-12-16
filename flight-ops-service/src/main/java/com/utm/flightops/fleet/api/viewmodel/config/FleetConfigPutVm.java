package com.utm.flightops.fleet.api.viewmodel.config;

import jakarta.validation.constraints.Size;

public record FleetConfigPutVm(
        @Size(min = 1, max = 100) String name,
        String description,
        ScoringWeightsVm weights,
        FleetThresholdsVm thresholds
) {
}
