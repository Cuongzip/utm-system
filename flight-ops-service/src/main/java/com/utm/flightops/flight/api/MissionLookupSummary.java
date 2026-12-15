package com.utm.flightops.flight.api;

import java.util.List;

public record MissionLookupSummary(
        String id,
        String code,
        String name,
        Double payloadWeightKg,
        String departureHubId,
        String arrivalHubId,
        Double estimatedDistance,
        Integer estimatedDuration,
        List<WaypointItem> waypoints
) {
    public record WaypointItem(
            Integer sequence,
            Double latitude,
            Double longitude,
            Double altitude,
            Integer hoverDurationSec
    ) {
    }
}
