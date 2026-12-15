package com.utm.flightops.fleet.api.viewmodel.assignment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DroneScoreVm(
        double proximity,
        double battery,
        double capability,
        double utilization,
        double maintenance
) {
}
