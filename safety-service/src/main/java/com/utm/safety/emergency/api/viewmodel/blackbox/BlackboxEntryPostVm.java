package com.utm.safety.emergency.api.viewmodel.blackbox;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.ZonedDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BlackboxEntryPostVm(
        String flightId,
        @NotBlank String droneId,
        String incidentId,
        @NotNull ZonedDateTime timestamp,
        @NotNull Double latitude,
        @NotNull Double longitude,
        @NotNull Double altitudeMsl,
        @NotNull Double groundSpeed,
        @NotNull Double heading,
        @NotNull Double batteryLevel,
        @NotNull Double signalStrength,
        String commandExecuted,
        Boolean emergencyActive,
        EmergencyType emergencyType,
        EmergencySeverity emergencySeverity,
        Boolean isEmergencyRecording
) {
}
