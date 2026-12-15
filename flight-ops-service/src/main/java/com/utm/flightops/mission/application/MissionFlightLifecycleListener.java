package com.utm.flightops.mission.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.flight.api.FlightLifecycleListener;
import org.springframework.stereotype.Component;

@Component
public class MissionFlightLifecycleListener implements FlightLifecycleListener {

    private final MissionExecutionService missionExecutionService;

    public MissionFlightLifecycleListener(MissionExecutionService missionExecutionService) {
        this.missionExecutionService = missionExecutionService;
    }

    @Override
    public void onFlightLifecycleEvent(FlightLifecycleEvent event) {
        if (event != null) {
            missionExecutionService.handleFlightLifecycleEvent(event);
        }
    }
}
