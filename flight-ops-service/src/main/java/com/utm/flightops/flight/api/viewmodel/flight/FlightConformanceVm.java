package com.utm.flightops.flight.api.viewmodel.flight;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.ZonedDateTime;

@Schema(description = "Instantaneous 4D flight conformance evaluation details")
public record FlightConformanceVm(
        @Schema(description = "Associated flight plan UUID identifier")
        String flightId,

        @Schema(description = "Conformance status: conformant, non_conforming, contingent, unknown")
        String status,

        @Schema(description = "Lateral deviation distance from designated route corridor in meters")
        Double crossTrackErrorM,

        @Schema(description = "Vertical altitude deviation error in meters")
        Double verticalErrorM,

        @Schema(description = "Permitted lateral flight corridor buffer radius in meters")
        Double corridorRadiusM,

        @Schema(description = "Permitted vertical altitude buffer in meters")
        Double altitudeBufferM,

        @Schema(description = "Last known drone latitude")
        Double currentLatitude,

        @Schema(description = "Last known drone longitude")
        Double currentLongitude,

        @Schema(description = "Last known drone altitude in meters")
        Double currentAltitude,

        @Schema(description = "Last known drone ground speed in m/s")
        Double currentSpeed,

        @Schema(description = "Last known drone heading in degrees")
        Double currentHeading,

        @Schema(description = "Timestamp of the last telemetry packet received")
        ZonedDateTime lastTelemetryTime,

        @Schema(description = "Timestamp when conformance was evaluated")
        ZonedDateTime lastEvaluatedAt,

        @Schema(description = "JSON details of active breach violations")
        String violationsJson,

        @Schema(description = "Creation timestamp")
        ZonedDateTime createdOn,

        @Schema(description = "Last modification timestamp")
        ZonedDateTime lastModifiedOn,

        @Schema(description = "Timestamp when continuous NON_CONFORMING state started")
        ZonedDateTime nonConformingSince,

        @Schema(description = "Timestamp when current excursion started")
        ZonedDateTime currentExcursionStartedAt,

        @Schema(description = "Total excursion count during active monitoring")
        Integer excursionCount,

        @Schema(description = "Total evaluated flight time in seconds")
        Long totalEvaluatedSeconds,

        @Schema(description = "Total non-conforming flight time in seconds")
        Long totalNonConformingSeconds,

        @Schema(description = "Cumulative conformance percentage (0-100)")
        Double conformanceRatePct,

        @Schema(description = "Last measured telemetry timestamp drift in seconds")
        Double lastTimeSyncDriftS,

        @Schema(description = "Latest normalized Remote ID operational status")
        String operationalStatus
) {
    public FlightConformanceVm(
            String flightId,
            String status,
            Double crossTrackErrorM,
            Double verticalErrorM,
            Double corridorRadiusM,
            Double altitudeBufferM,
            Double currentLatitude,
            Double currentLongitude,
            Double currentAltitude,
            Double currentSpeed,
            Double currentHeading,
            ZonedDateTime lastTelemetryTime,
            ZonedDateTime lastEvaluatedAt,
            String violationsJson,
            ZonedDateTime createdOn,
            ZonedDateTime lastModifiedOn) {
        this(flightId, status, crossTrackErrorM, verticalErrorM, corridorRadiusM, altitudeBufferM,
                currentLatitude, currentLongitude, currentAltitude, currentSpeed, currentHeading,
                lastTelemetryTime, lastEvaluatedAt, violationsJson, createdOn, lastModifiedOn,
                null, null, 0, 0L, 0L, 100.0, null, null);
    }
}

