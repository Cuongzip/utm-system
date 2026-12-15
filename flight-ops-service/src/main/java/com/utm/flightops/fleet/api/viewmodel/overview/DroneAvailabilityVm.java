package com.utm.flightops.fleet.api.viewmodel.overview;

import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;

import java.time.ZonedDateTime;

public record DroneAvailabilityVm(
        DroneClientVm drone,
        String status,
        String currentHubId,
        String currentMissionId,
        ZonedDateTime estimatedAvailableAt
) {
}
