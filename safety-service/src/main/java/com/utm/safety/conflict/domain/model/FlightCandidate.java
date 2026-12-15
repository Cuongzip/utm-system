package com.utm.safety.conflict.domain.model;

import com.utm.contracts.trajectory.Trajectory4DEngine;

import java.time.Instant;
import java.util.List;

public record FlightCandidate(
        String id,
        String flightNumber,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String status,
        Double cruisingAltitudeM,
        Instant scheduledDeparture,
        Instant scheduledArrival,
        List<Trajectory4DEngine.Waypoint3D> plannedWaypoints,
        List<Trajectory4DEngine.Waypoint3D> contingencyWaypoints,
        Double corridorRadiusM,
        Double altitudeBufferM,
        Integer priority,
        Boolean specialOperation,
        Instant createdOn,
        String flightType
) {
    public FlightCandidate {
        plannedWaypoints = plannedWaypoints == null ? List.of() : List.copyOf(plannedWaypoints);
        contingencyWaypoints = contingencyWaypoints == null ? List.of() : List.copyOf(contingencyWaypoints);
    }

    public List<Trajectory4DEngine.Waypoint3D> effectiveWaypoints() {
        if ("diverted".equalsIgnoreCase(status) && contingencyWaypoints.size() >= 2) {
            return contingencyWaypoints;
        }
        return plannedWaypoints;
    }
}
