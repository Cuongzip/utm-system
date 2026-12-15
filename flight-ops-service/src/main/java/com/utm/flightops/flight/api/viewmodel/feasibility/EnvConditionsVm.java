package com.utm.flightops.flight.api.viewmodel.feasibility;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Environmental conditions for energy calculation")
public record EnvConditionsVm(
        Double windSpeedMs,
        Double windDirectionDeg,
        Double windGustMs
) {
    public EnvConditionsVm(Double windSpeedMs) {
        this(windSpeedMs, null, null);
    }
}

