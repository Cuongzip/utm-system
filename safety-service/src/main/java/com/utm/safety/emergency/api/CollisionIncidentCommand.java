package com.utm.safety.emergency.api;

import java.util.Map;

public record CollisionIncidentCommand(
        String droneId,
        String flightId,
        String conflictId,
        String emergencyType,
        String severity,
        String message,
        Double latitude,
        Double longitude,
        Double altitude,
        Map<String, Object> detectionData,
        String executedAction
) {
}
