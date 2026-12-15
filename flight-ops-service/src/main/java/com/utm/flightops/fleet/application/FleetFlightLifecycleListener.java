package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.flight.api.FlightLifecycleListener;
import org.springframework.stereotype.Component;

@Component
public class FleetFlightLifecycleListener implements FlightLifecycleListener {

    private final FleetService fleetService;

    public FleetFlightLifecycleListener(FleetService fleetService) {
        this.fleetService = fleetService;
    }

    @Override
    public void onFlightLifecycleEvent(FlightLifecycleEvent event) {
        if (event != null) {
            fleetService.handleFlightLifecycleEvent(event);
        }
    }
}
