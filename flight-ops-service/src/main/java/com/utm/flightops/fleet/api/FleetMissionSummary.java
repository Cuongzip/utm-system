package com.utm.flightops.fleet.api;

import java.time.ZonedDateTime;
import java.util.List;

public record FleetMissionSummary(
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
