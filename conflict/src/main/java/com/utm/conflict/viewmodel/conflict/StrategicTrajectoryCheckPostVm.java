package com.utm.conflict.viewmodel.conflict;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.time.ZonedDateTime;
import java.util.List;

@Schema(description = "Strategic pre-flight 4D trajectory deconfliction request payload")
public record StrategicTrajectoryCheckPostVm(
        @NotEmpty(message = "Waypoints are required for 4D trajectory deconfliction")
        @Valid
        @Schema(description = "Ordered list of 3D waypoints defining the proposed trajectory")
        List<StrategicTrajectoryPointVm> waypoints,

        @Schema(description = "Proposed departure timestamp")
        ZonedDateTime scheduledDeparture,

        @Schema(description = "Proposed arrival timestamp")
        ZonedDateTime scheduledArrival,

        @Schema(description = "Nominal cruise speed in m/s (default 15.0)", example = "15.0")
        Double speedMps,

        @Schema(description = "Optional flight ID to exclude from conflict comparison (when re-checking an existing flight)")
        String excludeFlightId,

        @Schema(description = "Declared horizontal corridor radius buffer in meters (default 15.0)")
        Double corridorRadiusM,

        @Schema(description = "Declared vertical altitude buffer in meters (default 10.0)")
        Double altitudeBufferM,

        @Schema(description = "Ordinal 4D strategic priority (0..100, ASTM F3548-21)")
        Integer priority,

        @Schema(description = "Special emergency/SAR/security flag forcing minimum priority 100")
        Boolean specialOperation,

        @Schema(description = "Original flight submission timestamp for FCFS tie-breaking")
        ZonedDateTime submittedAt
) {
    public StrategicTrajectoryCheckPostVm(
            List<StrategicTrajectoryPointVm> waypoints,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            Double speedMps,
            String excludeFlightId
    ) {
        this(waypoints, scheduledDeparture, scheduledArrival, speedMps, excludeFlightId,
                null, null, 0, Boolean.FALSE, null);
    }
}
