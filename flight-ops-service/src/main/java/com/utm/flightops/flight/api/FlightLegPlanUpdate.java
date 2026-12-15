package com.utm.flightops.flight.api;

public record FlightLegPlanUpdate(
        String droneId,
        String departureHubId,
        String dependsOnFlightId
) {
    public static FlightLegPlanUpdate forDrone(String droneId) {
        return new FlightLegPlanUpdate(droneId, null, null);
    }

    public static FlightLegPlanUpdate forDepartureHub(String departureHubId) {
        return new FlightLegPlanUpdate(null, departureHubId, null);
    }

    public static FlightLegPlanUpdate forDependsOnFlight(String dependsOnFlightId) {
        return new FlightLegPlanUpdate(null, null, dependsOnFlightId);
    }
}
