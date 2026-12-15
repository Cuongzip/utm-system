package com.utm.flightops.flight.api;

import com.utm.contracts.kafka.event.FlightLifecycleEvent;

public interface FlightLifecycleListener {

    void onFlightLifecycleEvent(FlightLifecycleEvent event);
}
