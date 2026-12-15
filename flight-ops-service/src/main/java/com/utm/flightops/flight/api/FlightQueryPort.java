package com.utm.flightops.flight.api;

import java.util.Optional;

public interface FlightQueryPort {

    Optional<FlightBriefSummary> findFlightById(String flightId);
}
