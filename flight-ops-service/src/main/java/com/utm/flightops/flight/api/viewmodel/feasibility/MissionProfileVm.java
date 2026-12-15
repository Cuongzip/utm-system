package com.utm.flightops.flight.api.viewmodel.feasibility;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Flight mission profile parameters for energy calculation")
public record MissionProfileVm(
        double distanceM,
        double hoverTimeS,
        double payloadKg,
        List<List<Double>> routeCoordinates
) {
    public MissionProfileVm(double distanceM, double hoverTimeS, double payloadKg) {
        this(distanceM, hoverTimeS, payloadKg, null);
    }
}

