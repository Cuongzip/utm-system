package com.utm.intelligence.shared.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SimulationSessionClientVm(
        String id,
        String flightId,
        String droneId,
        String status
) {
}
