package com.utm.simulation.demo.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AlertClientVm(
        String id,
        String flightId,
        String droneId,
        String conflictId,
        String status
) {
}
