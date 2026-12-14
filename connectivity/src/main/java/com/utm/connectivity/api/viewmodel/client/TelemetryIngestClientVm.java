package com.utm.connectivity.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TelemetryIngestClientVm(
        String droneId,
        String flightId,
        Double latitude,
        Double longitude,
        Double altitude,
        Double speed,
        Double heading,
        Double pitch,
        Double roll,
        Double yaw,
        Double batteryPercentage,
        ZonedDateTime recordedAt,
        Double altitudeAgl,
        Double verticalSpeed,
        Double batteryVoltage,
        Double batteryTemperature,
        Double batteryDischargeRate,
        Double signalStrength,
        Double gpsHdop,
        Integer gpsSatellites,
        String flightMode,
        String systemStatus,
        String source,
        List<String> warnings,
        List<String> errors
) {
    public TelemetryIngestClientVm(
            String droneId, String flightId, Double latitude, Double longitude, Double altitude,
            Double speed, Double heading, Double pitch, Double roll, Double yaw,
            Double batteryPercentage, ZonedDateTime recordedAt) {
        this(droneId, flightId, latitude, longitude, altitude, speed, heading, pitch, roll, yaw,
                batteryPercentage, recordedAt, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    public TelemetryIngestClientVm(
            String droneId, String flightId, Double latitude, Double longitude, Double altitude,
            Double speed, Double heading, Double pitch, Double roll, Double yaw,
            Double batteryPercentage, ZonedDateTime recordedAt,
            Double signalStrength, String flightMode, String source) {
        this(droneId, flightId, latitude, longitude, altitude, speed, heading, pitch, roll, yaw,
                batteryPercentage, recordedAt, null, null, null, null, null,
                signalStrength, null, null, flightMode, null, source, null, null);
    }
}
