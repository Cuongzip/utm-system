package com.utm.telemetrygw.connectivity.domain.model;

import java.time.ZonedDateTime;
import java.util.List;

public record NormalizedTelemetryMessage(
        String deviceId,
        String deviceIdentifier,
        String droneId,
        String protocol,
        Double latitude,
        Double longitude,
        Double altitude,
        Double altitudeAgl,
        Double speed,
        Double verticalSpeed,
        Double heading,
        Double pitch,
        Double roll,
        Double yaw,
        Double batteryPercentage,
        Double batteryVoltage,
        Double batteryTemperature,
        Double batteryDischargeRate,
        Double signalStrength,
        Double gpsHdop,
        Integer gpsSatellites,
        String flightMode,
        String systemStatus,
        Boolean armed,
        List<String> warnings,
        List<String> errors,
        ZonedDateTime recordedAt
) {
}
