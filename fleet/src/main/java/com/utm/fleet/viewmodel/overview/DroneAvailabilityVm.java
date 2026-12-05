package com.utm.fleet.viewmodel.overview;

import com.utm.fleet.viewmodel.client.DroneClientVm;

import java.time.ZonedDateTime;

public record DroneAvailabilityVm(
        DroneClientVm drone,
        String status,
        String currentHubId,
        String currentMissionId,
        ZonedDateTime estimatedAvailableAt
) {
}
