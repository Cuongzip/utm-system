package com.utm.flightops.fleet.api;

public record LegEnergySpecInput(
        int legIndex,
        String departureHubId,
        String arrivalHubId,
        double distanceMeters,
        double totalHoverSeconds,
        double payloadWeightKg,
        boolean resetsBatteryAfterLeg
) {
}
