package com.utm.safety.conflict.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;
import java.util.Locale;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TelemetryBriefVm(
        String flightId,
        String droneId,
        Double latitude,
        Double longitude,
        Double altitude,
        Double speed,
        Double heading,
        Double verticalSpeed,
        String flightMode,
        Double horizontalAccuracyM,
        Double verticalAccuracyM,
        Double altitudeAgl,
        String horizontalAccuracy,
        String verticalAccuracy,
        String operationalStatus,
        ZonedDateTime timestamp
) {
    public TelemetryBriefVm(
            String flightId, String droneId, Double latitude, Double longitude,
            Double altitude, Double speed, Double heading, Double verticalSpeed,
            String flightMode, Double horizontalAccuracyM, Double verticalAccuracyM,
            Double altitudeAgl, String horizontalAccuracy, String verticalAccuracy,
            String operationalStatus) {
        this(flightId, droneId, latitude, longitude, altitude, speed, heading, verticalSpeed,
                flightMode, horizontalAccuracyM, verticalAccuracyM, altitudeAgl,
                horizontalAccuracy, verticalAccuracy, operationalStatus, null);
    }

    public TelemetryBriefVm(
            String flightId, String droneId, Double latitude, Double longitude,
            Double altitude, Double speed, Double heading, Double verticalSpeed,
            String flightMode, Double horizontalAccuracyM, Double verticalAccuracyM) {
        this(flightId, droneId, latitude, longitude, altitude, speed, heading, verticalSpeed,
                flightMode, horizontalAccuracyM, verticalAccuracyM, null, null, null, null, null);
    }

    public TelemetryBriefVm(
            String flightId, String droneId, Double latitude, Double longitude,
            Double altitude, Double speed, Double heading, Double verticalSpeed, String flightMode) {
        this(flightId, droneId, latitude, longitude, altitude, speed, heading, verticalSpeed,
                flightMode, null, null, null, null, null, null, null);
    }

    public TelemetryBriefVm(
            String flightId, String droneId, Double latitude, Double longitude,
            Double altitude, Double speed, Double heading, Double verticalSpeed) {
        this(flightId, droneId, latitude, longitude, altitude, speed, heading, verticalSpeed,
                null, null, null, null, null, null, null, null);
    }

    public TelemetryBriefVm(
            String flightId, String droneId, Double latitude, Double longitude,
            Double altitude, Double speed, Double heading) {
        this(flightId, droneId, latitude, longitude, altitude, speed, heading,
                null, null, null, null, null, null, null, null, null);
    }

    public TelemetryBriefVm(Double latitude, Double longitude, Double altitude, Double speed, Double heading) {
        this(null, null, latitude, longitude, altitude, speed, heading,
                null, null, null, null, null, null, null, null, null);
    }

    public Double effectiveAltitudeM() {
        return altitude != null ? altitude : altitudeAgl;
    }

    public Double effectiveHorizontalAccuracyM() {
        if (horizontalAccuracyM != null && horizontalAccuracyM > 0.0) {
            return horizontalAccuracyM;
        }
        if (horizontalAccuracy == null || horizontalAccuracy.isBlank()) {
            return null;
        }
        return switch (horizontalAccuracy.trim().toUpperCase(Locale.ROOT).replace("_", "")) {
            case "HA1M" -> 1.0;
            case "HA3M" -> 3.0;
            case "HA10M" -> 10.0;
            case "HA30M" -> 30.0;
            case "HA005NM" -> 92.6;
            case "HA01NM" -> 185.2;
            case "HA03NM" -> 555.6;
            case "HA05NM" -> 926.0;
            case "HA1NM" -> 1852.0;
            case "HA2NM" -> 3704.0;
            case "HA4NM" -> 7408.0;
            case "HA10NM", "HA10NMPLUS" -> 18520.0;
            default -> null;
        };
    }

    public Double effectiveVerticalAccuracyM() {
        if (verticalAccuracyM != null && verticalAccuracyM > 0.0) {
            return verticalAccuracyM;
        }
        if (verticalAccuracy == null || verticalAccuracy.isBlank()) {
            return null;
        }
        return switch (verticalAccuracy.trim().toUpperCase(Locale.ROOT).replace("_", "")) {
            case "VA1M" -> 1.0;
            case "VA3M" -> 3.0;
            case "VA10M" -> 10.0;
            case "VA25M" -> 25.0;
            case "VA45M" -> 45.0;
            case "VA150M", "VA150MPLUS" -> 150.0;
            default -> null;
        };
    }

    public boolean isEmergencyManeuverOrStatus() {
        if (operationalStatus != null && "emergency".equalsIgnoreCase(operationalStatus.trim())) {
            return true;
        }
        if (flightMode == null || flightMode.isBlank()) {
            return false;
        }
        String mode = flightMode.trim().toUpperCase(Locale.ROOT);
        return "RTL".equals(mode)
                || "AUTO_RTL".equals(mode)
                || "DIVERT".equals(mode)
                || "EMERGENCY_STOP".equals(mode)
                || "LANDING".equals(mode)
                || "AUTO_LAND".equals(mode)
                || "CONTINGENCY".equals(mode);
    }
}
