package com.utm.flightops.fleet.api.viewmodel.assignment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AlternativeDroneVm(
        String droneId,
        String registrationNumber,
        double score,
        DroneScoreVm scores,
        String reason,
        LocalizedMessageVm reasonMessage
) {
    public AlternativeDroneVm(
            String droneId,
            String registrationNumber,
            double score,
            DroneScoreVm scores,
            String reason
    ) {
        this(droneId, registrationNumber, score, scores, reason, null);
    }
}
