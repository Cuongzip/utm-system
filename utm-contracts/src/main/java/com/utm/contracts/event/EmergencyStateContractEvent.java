package com.utm.contracts.event;

import java.time.Instant;

public record EmergencyStateContractEvent(
        String eventType,
        String incidentId,
        String incidentNumber,
        String droneId,
        String flightId,
        String emergencyType,
        String severity,
        String status,
        String responseAction,
        String message,
        Instant occurredAt
) {
    public static final String INCIDENT_CREATED = "INCIDENT_CREATED";
    public static final String INCIDENT_RESOLVED = "INCIDENT_RESOLVED";
    public static final String MODE_CHANGED = "MODE_CHANGED";
}
