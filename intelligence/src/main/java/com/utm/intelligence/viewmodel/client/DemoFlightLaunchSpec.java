package com.utm.intelligence.viewmodel.client;

import java.util.List;

public record DemoFlightLaunchSpec(
        String flightNumberPrefix,
        String droneRegistration,
        String departureHubId,
        String arrivalHubId,
        double cruisingAltitudeM,
        double speedMps,
        List<RoutePointVm> waypoints
) {
}
