package com.utm.fleet.viewmodel.assignment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AlternativeDroneVm(
        String droneId,
        String registrationNumber,
        double score,
        DroneScoreVm scores,
        String reason
) {
}
