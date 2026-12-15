package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.flight.FlightConformanceVm;

import java.util.List;

public interface FlightConformanceService {

    FlightConformanceVm getConformance(String flightId);

    FlightConformanceVm evaluateFlightConformance(String flightId);

    void checkActiveFlightsConformance();

    default void recordCommandedAltitudeOverride(String flightId, Double targetAltitudeM) {
    }

    default void clearCommandedAltitudeOverride(String flightId) {
    }

    default void releaseCommandedAltitudeOverrideWithGrace(String flightId, long graceSeconds) {
        clearCommandedAltitudeOverride(flightId);
    }

    default void recordContingencyCorridor(String flightId, List<List<Double>> corridorCoordinates) {
    }

    default void clearContingencyCorridor(String flightId) {
    }
}


