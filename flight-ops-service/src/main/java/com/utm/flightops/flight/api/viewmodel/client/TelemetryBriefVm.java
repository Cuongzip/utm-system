package com.utm.flightops.flight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.ZonedDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Brief flight telemetry GPS position and dynamics")
public record TelemetryBriefVm(
        @Schema(description = "GPS Latitude coordinate", example = "10.7769")
        Double latitude,

        @Schema(description = "GPS Longitude coordinate", example = "106.7009")
        Double longitude,

        @Schema(description = "Altitude MSL in meters", example = "120.0")
        Double altitude,

        @Schema(description = "Ground speed in m/s", example = "15.5")
        Double speed,

        @Schema(description = "Heading in degrees (0-360)", example = "45.0")
        Double heading,

        @Schema(description = "Remaining battery percentage (0-100%)", example = "82.5")
        @JsonAlias({"batteryPercentage", "batteryLevel", "battery"})
        Double batteryPercentage,

        @Schema(description = "Telemetry timestamp")
        @JsonAlias({"timestamp", "recordedAt", "createdOn"})
        ZonedDateTime timestamp,

        @Schema(description = "Autopilot flight mode", example = "AUTONOMOUS")
        String flightMode,

        @Schema(description = "Vertical climb/descent speed in m/s", example = "-3.5")
        Double verticalSpeed,

        @Schema(description = "Altitude AGL in meters", example = "50.0")
        Double altitudeAgl,

        @Schema(description = "Telemetry origin source", example = "mavlink")
        String source,

        @Schema(description = "ASTM F3411 operational status", example = "airborne")
        String operationalStatus,

        @Schema(description = "Horizontal accuracy enum", example = "HA3m")
        String horizontalAccuracy,

        @Schema(description = "Vertical accuracy enum", example = "VA10m")
        String verticalAccuracy,

        @Schema(description = "Speed accuracy enum", example = "SA1mps")
        String speedAccuracy,

        @Schema(description = "Height reference type", example = "ground_level")
        String heightReference,

        @Schema(description = "Timestamp accuracy in seconds", example = "0.1")
        Double timestampAccuracyS
) {
    public TelemetryBriefVm(
            Double latitude,
            Double longitude,
            Double altitude,
            Double speed,
            Double heading,
            Double batteryPercentage,
            ZonedDateTime timestamp) {
        this(latitude, longitude, altitude, speed, heading, batteryPercentage, timestamp,
                null, null, null, null, null, null, null, null, null, null);
    }

    public TelemetryBriefVm(
            Double latitude,
            Double longitude,
            Double altitude,
            Double speed,
            Double heading,
            Double batteryPercentage,
            ZonedDateTime timestamp,
            String flightMode,
            Double verticalSpeed) {
        this(latitude, longitude, altitude, speed, heading, batteryPercentage, timestamp,
                flightMode, verticalSpeed, null, null, null, null, null, null, null, null);
    }

    public TelemetryBriefVm(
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
        this(latitude, longitude, altitude, speed, heading, batteryPercentage, timestamp,
                flightMode, verticalSpeed, altitudeAgl, null, null, null, null, null, null, null);
    }

    public TelemetryBriefVm(
            Double latitude,
            Double longitude,
            Double altitude,
            Double speed,
            Double heading,
            Double batteryPercentage,
            ZonedDateTime timestamp,
            String flightMode,
            Double verticalSpeed,
            Double altitudeAgl,
            String source) {
        this(latitude, longitude, altitude, speed, heading, batteryPercentage, timestamp,
                flightMode, verticalSpeed, altitudeAgl, source, null, null, null, null, null, null);
    }

    public boolean isExternalSource() {
        if (source == null || source.isBlank()) {
            return false;
        }
        String normalized = source.trim();
        return !"simulation".equalsIgnoreCase(normalized) && !"simulator".equalsIgnoreCase(normalized);
    }

    public Double getEffectiveAltitudeAgl() {
        return altitudeAgl != null ? altitudeAgl : altitude;
    }

    public ZonedDateTime getEffectiveTimestamp() {
        return timestamp != null ? timestamp : ZonedDateTime.now();
    }
}

