package com.utm.intelligence.shared.model;

public record LaunchedDemoFlightVm(
        String flightId,
        String flightNumber,
        String droneId,
        String departureHubId,
        String simulationSessionId
) {
}
