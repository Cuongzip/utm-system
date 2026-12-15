package com.utm.flightops.fleet.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MissionClientVm(
        String id,
        String code,
        String name,
        String status,
        String departureHubId,
        String arrivalHubId,
        String droneId,
        Double payloadWeightKg,
        Double estimatedDistance,
        Integer estimatedDuration,
        List<String> requiredCapabilities,
        ZonedDateTime scheduledAt,
        ZonedDateTime createdOn
) {
}
