package com.utm.intelligence.viewmodel.client;

public record LaunchedDemoFlightVm(
        String flightId,
        String flightNumber,
        String droneId,
        String departureHubId,
        String simulationSessionId
) {
}
