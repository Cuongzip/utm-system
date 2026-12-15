package com.utm.flightops.fleet.api.viewmodel.config;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ScoringWeightsVm(
        double proximity,
        double battery,
        double capability,
        double utilization,
        double maintenance
) {
    @JsonCreator
    public static ScoringWeightsVm of(
            @JsonProperty("proximity") Double proximity,
            @JsonProperty("battery") Double battery,
            @JsonProperty("capability") Double capability,
            @JsonProperty("utilization") Double utilization,
            @JsonProperty("maintenance") Double maintenance
    ) {
        ScoringWeightsVm d = balancedDefault();
        return new ScoringWeightsVm(
                proximity != null ? proximity : d.proximity(),
                battery != null ? battery : d.battery(),
                capability != null ? capability : d.capability(),
                utilization != null ? utilization : d.utilization(),
                maintenance != null ? maintenance : d.maintenance()
        );
    }

    public static ScoringWeightsVm balancedDefault() {
        return new ScoringWeightsVm(0.25, 0.20, 0.25, 0.15, 0.15);
    }
}
