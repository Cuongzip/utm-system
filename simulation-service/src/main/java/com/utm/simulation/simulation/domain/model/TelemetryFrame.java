package com.utm.simulation.simulation.domain.model;

import java.time.ZonedDateTime;

public record TelemetryFrame(
        String droneId,
        String flightId,
        double latitude,
        double longitude,
        double altitude,
        double speed,
        double heading,
        double pitch,
        double roll,
        double yaw,
        double batteryPercentage,
        ZonedDateTime recordedAt,
        double verticalSpeed,
        double signalStrength,
        double gpsHdop,
        int gpsSatellites,
        String flightMode,
        String source,
        double altitudeAgl,
        double batteryVoltage,
        double batteryTemperature,
        double batteryDischargeRate,
        String operationalStatus,
        String horizontalAccuracy,
        String verticalAccuracy
) {
}
