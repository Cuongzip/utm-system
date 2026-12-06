package com.utm.flight.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ActiveTelemetryClientVm(
        String flightId,
        Double latitude,
        Double longitude,
        Double altitude,
        Double speed,
        Double heading,
        @JsonAlias({"batteryPercentage", "batteryLevel", "battery"})
        Double batteryPercentage,
        @JsonAlias({"timestamp", "createdOn"})
        ZonedDateTime timestamp,
        String flightMode,
        Double verticalSpeed,
        Double altitudeAgl
) {
}
