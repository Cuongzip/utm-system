package com.utm.conflict.viewmodel.conflict;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.ZonedDateTime;

@Schema(description = "Detected 4D separation conflict against an existing scheduled or active flight")
public record TrajectoryConflictDetailVm(
        @Schema(description = "ID of the conflicting flight")
        String conflictingFlightId,

        @Schema(description = "Flight number of the conflicting flight")
        String conflictingFlightNumber,

        @Schema(description = "Minimum horizontal separation in meters")
        double horizontalDistanceM,

        @Schema(description = "Minimum vertical separation in meters")
        double verticalDistanceM,

        @Schema(description = "Estimated timestamp of closest point of approach")
        ZonedDateTime conflictTimestamp,

        @Schema(description = "Conflict midpoint latitude")
        double latitude,

        @Schema(description = "Conflict midpoint longitude")
        double longitude,

        @Schema(description = "Conflict midpoint altitude in meters")
        double altitude,

        @Schema(description = "Predicted conflict severity")
        String severity,

        @Schema(description = "Human-readable conflict summary")
        String reason,

        @Schema(description = "Whether this conflict blocks authorization (false if candidate preempts lower priority)")
        Boolean blocking,

        @Schema(description = "Priority arbitration outcome (PREEMPTS_LOWER_PRIORITY, BLOCKED_BY_HIGHER_PRIORITY, BLOCKED_FCFS)")
        String arbitration,

        @Schema(description = "Effective strategic priority of the candidate flight")
        Integer candidatePriority,

        @Schema(description = "Effective strategic priority of the conflicting existing flight")
        Integer existingPriority
) {
    public TrajectoryConflictDetailVm(
            String conflictingFlightId,
            String conflictingFlightNumber,
            double horizontalDistanceM,
            double verticalDistanceM,
            ZonedDateTime conflictTimestamp,
            double latitude,
            double longitude,
            double altitude,
            String severity,
            String reason
    ) {
        this(conflictingFlightId, conflictingFlightNumber, horizontalDistanceM, verticalDistanceM,
                conflictTimestamp, latitude, longitude, altitude, severity, reason,
                Boolean.TRUE, "BLOCKED_FCFS", 0, 0);
    }
}
