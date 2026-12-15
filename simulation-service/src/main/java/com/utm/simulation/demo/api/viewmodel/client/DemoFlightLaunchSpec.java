package com.utm.simulation.demo.api.viewmodel.client;

import java.util.List;

public record DemoFlightLaunchSpec(
        String flightNumberPrefix,
        String droneRegistration,
        String departureHubId,
        String arrivalHubId,
        double cruisingAltitudeM,
        double speedMps,
        List<RoutePointVm> waypoints,
        Integer priority
) {
    public DemoFlightLaunchSpec(
            String flightNumberPrefix,
            String droneRegistration,
            String departureHubId,
            String arrivalHubId,
            double cruisingAltitudeM,
            double speedMps,
            List<RoutePointVm> waypoints
    ) {
        this(flightNumberPrefix, droneRegistration, departureHubId, arrivalHubId, cruisingAltitudeM, speedMps, waypoints, null);
    }
}
