package com.utm.conflict.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record EmergencyReportPostVm(
        String droneId,
        String flightId,
        String emergencyType,
        String severity,
        String message,
        Map<String, Object> detectionData,
        Double latitude,
        Double longitude,
        Double altitude
) {
}
