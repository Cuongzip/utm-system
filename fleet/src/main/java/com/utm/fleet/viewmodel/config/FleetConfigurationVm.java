package com.utm.fleet.viewmodel.config;

import java.time.ZonedDateTime;

public record FleetConfigurationVm(
        String id,
        String name,
        String description,
        ScoringWeightsVm weights,
        FleetThresholdsVm thresholds,
        boolean isPreset,
        boolean isActive,
        ZonedDateTime createdOn,
        String createdBy,
        ZonedDateTime lastModifiedOn
) {
}
