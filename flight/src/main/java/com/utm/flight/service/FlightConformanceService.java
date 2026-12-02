package com.utm.flight.service;

import com.utm.flight.viewmodel.flight.FlightConformanceVm;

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
}


