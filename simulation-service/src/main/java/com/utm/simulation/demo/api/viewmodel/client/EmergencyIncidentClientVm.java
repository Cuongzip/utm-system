package com.utm.simulation.demo.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record EmergencyIncidentClientVm(
        String id,
        String incidentNumber,
        String emergencyType,
        String severity,
        String status,
        String message,
        String droneId,
        String flightId,
        ZonedDateTime detectedAt
) {
    public EmergencyIncidentClientVm(
            String id,
            String incidentNumber,
            String emergencyType,
            String severity,
            String status,
            String message,
            String droneId,
            ZonedDateTime detectedAt
    ) {
        this(id, incidentNumber, emergencyType, severity, status, message, droneId, null, detectedAt);
    }
}
