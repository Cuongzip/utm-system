package com.utm.simulation.simulation.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ConnectivityDeviceBriefVm(
        String id,
        String droneId,
        String deviceIdentifier,
        String registrationStatus,
        String connectionStatus,
        String socketId,
        ZonedDateTime lastSeenAt
) {
}
