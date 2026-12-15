package com.utm.flightops.flight.api;

public record FlightBriefSummary(
        String id,
        String flightNumber,
        String droneId,
        String pilotId,
        String status,
        String authorizationStatus
) {
}
