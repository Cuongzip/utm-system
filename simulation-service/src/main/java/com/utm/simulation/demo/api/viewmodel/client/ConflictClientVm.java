package com.utm.simulation.demo.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ConflictClientVm(
        String id,
        String conflictType,
        String severity,
        String status,
        String primaryFlightId,
        String secondaryFlightId,
        ZonedDateTime detectedAt
) {
}
