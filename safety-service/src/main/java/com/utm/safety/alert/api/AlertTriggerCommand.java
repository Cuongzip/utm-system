package com.utm.safety.alert.api;

import java.util.Map;

public record AlertTriggerCommand(
        String alertType,
        String severity,
        String flightId,
        String droneId,
        String hubId,
        String conflictId,
        String incidentId,
        String message,
        Map<String, Object> detailsJson
) {
}
