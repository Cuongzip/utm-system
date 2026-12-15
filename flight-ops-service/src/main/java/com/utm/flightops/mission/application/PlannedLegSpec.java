package com.utm.flightops.mission.application;

import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;

import java.util.List;

public record PlannedLegSpec(
        int legIndex,
        String departureHubId,
        String arrivalHubId,
        StopoverType stopoverType,
        int groundTimeMinutes,
        double payloadWeightKg,
        double distanceMeters,
        double totalHoverSeconds,
        double estimatedEnergyWh,
        List<Waypoint> waypoints) {
}
