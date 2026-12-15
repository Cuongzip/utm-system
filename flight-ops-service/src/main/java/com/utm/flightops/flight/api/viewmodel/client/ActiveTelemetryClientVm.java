package com.utm.flightops.flight.api.viewmodel.client;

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
        Double altitudeAgl,
        String source,
        String operationalStatus,
        String horizontalAccuracy,
        String verticalAccuracy,
        String speedAccuracy,
        String heightReference,
        Double timestampAccuracyS
) {
    public ActiveTelemetryClientVm(
            String flightId,
            Double latitude,
            Double longitude,
            Double altitude,
            Double speed,
            Double heading,
            Double batteryPercentage,
            ZonedDateTime timestamp,
            String flightMode,
            Double verticalSpeed,
            Double altitudeAgl) {
        this(flightId, latitude, longitude, altitude, speed, heading, batteryPercentage, timestamp,
                flightMode, verticalSpeed, altitudeAgl, null, null, null, null, null, null, null);
    }
}
