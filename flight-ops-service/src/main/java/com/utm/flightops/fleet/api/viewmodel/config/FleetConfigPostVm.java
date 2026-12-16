package com.utm.flightops.fleet.api.viewmodel.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record FleetConfigPostVm(
        @NotBlank @Size(min = 1, max = 100) String name,
        String description,
        ScoringWeightsVm weights,
        FleetThresholdsVm thresholds
) {
}
