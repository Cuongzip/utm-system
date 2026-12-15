package com.utm.flightops.mission.domain.model;

import java.util.List;

public record MissionLegDomain(
        int legIndex,
        String departureHubId,
        String arrivalHubId,
        StopoverType stopoverType,
        int groundTimeMinutes,
        double payloadWeightKg,
        double distanceMeters,
        double totalHoverSeconds,
        double estimatedEnergyWh,
        List<MissionWaypointNode> waypoints
) {
}
