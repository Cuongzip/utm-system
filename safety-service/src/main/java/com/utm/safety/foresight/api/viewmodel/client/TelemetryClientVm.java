package com.utm.safety.foresight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TelemetryClientVm(
        String flightId,
        String droneId,
        Double latitude,
        Double longitude,
        Double altitude,
        Double speed,
        Double heading,
        Double verticalSpeed,
        String flightMode,
        Double batteryPercentage
) {
    public TelemetryClientVm(
            String flightId,
            String droneId,
            Double latitude,
            Double longitude,
            Double altitude,
            Double speed,
            Double heading,
            Double verticalSpeed,
            String flightMode
    ) {
        this(flightId, droneId, latitude, longitude, altitude, speed, heading, verticalSpeed, flightMode, null);
    }

    public TelemetryClientVm(
            String flightId,
            String droneId,
            Double latitude,
            Double longitude,
            Double altitude,
            Double speed,
            Double heading,
            Double verticalSpeed
    ) {
        this(flightId, droneId, latitude, longitude, altitude, speed, heading, verticalSpeed, null, null);
    }
}
