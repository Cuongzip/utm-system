package com.utm.flightops.flight.api;

import java.util.Optional;

public interface FlightCommandPort {

    Optional<FlightBriefSummary> createFlight(CreateFlightCommand command);

    default boolean abortFlight(String flightId, String reason) {
        return false;
    }

    default boolean reassignFlightDrone(String flightId, String newDroneId) {
        return false;
    }

    default boolean updateFlightLegPlan(String flightId, FlightLegPlanUpdate update) {
        return false;
    }
}
