package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;

public interface FlightLandingExecutor {

    FlightVm completeFlight(String id, String landingHubId);

    FlightVm abortFlight(String id, FlightAbortVm abortVm);
}
