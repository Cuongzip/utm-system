package com.utm.flightops.flight.api;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;

public interface FlightLifecycleListener {

    void onFlightLifecycleEvent(FlightLifecycleEvent event);
}
