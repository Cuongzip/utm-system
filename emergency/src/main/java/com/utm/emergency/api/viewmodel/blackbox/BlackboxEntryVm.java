package com.utm.emergency.api.viewmodel.blackbox;

import com.utm.emergency.domain.model.EmergencySeverity;
import com.utm.emergency.domain.model.EmergencyType;

import java.time.ZonedDateTime;

public record BlackboxEntryVm(
        String id,
        String flightId,
        String droneId,
        String incidentId,
        ZonedDateTime timestamp,
        Double latitude,
        Double longitude,
        Double altitudeMsl,
        Double groundSpeed,
        Double heading,
        Double batteryLevel,
        Double signalStrength,
        String commandExecuted,
        boolean emergencyActive,
        EmergencyType emergencyType,
        EmergencySeverity emergencySeverity,
        boolean isEmergencyRecording,
        ZonedDateTime createdOn
) {
}
