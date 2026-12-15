package com.utm.simulation.demo.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DroneClientVm(
        String id,
        String registrationNumber,
        String model,
        String status,
        String currentHubId,
        String homeHubId,
        String ownerId
) {
    public DroneClientVm(
            String id,
            String registrationNumber,
            String model,
            String status,
            String currentHubId,
            String homeHubId
    ) {
        this(id, registrationNumber, model, status, currentHubId, homeHubId, null);
    }
}
