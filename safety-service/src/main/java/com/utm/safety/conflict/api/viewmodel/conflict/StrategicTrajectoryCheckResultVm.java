package com.utm.safety.conflict.api.viewmodel.conflict;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Result of strategic 4D pre-flight trajectory deconfliction")
public record StrategicTrajectoryCheckResultVm(
        @Schema(description = "True if the 4D trajectory has zero separation conflicts")
        boolean clear,
        @Schema(description = "Total number of existing flights evaluated against the trajectory")
        int evaluatedFlightsCount,
        @Schema(description = "List of detected 4D separation conflicts")
        List<TrajectoryConflictDetailVm> conflicts,
        @Schema(description = "Strategic deconfliction recommendation")
        String recommendation,
        @Schema(description = "Flight IDs preempted by higher priority or special operation status")
        List<String> preemptedFlightIds,
        @Schema(description = "True when upstream verification sources were degraded and clearance could not be confirmed")
        boolean degraded,
        @Schema(description = "Upstream sources that failed during strategic trajectory verification")
        List<String> degradedSources
) {
    public StrategicTrajectoryCheckResultVm(
            boolean clear,
            int evaluatedFlightsCount,
            List<TrajectoryConflictDetailVm> conflicts,
            String recommendation) {
        this(clear, evaluatedFlightsCount, conflicts, recommendation, List.of(), false, List.of());
    }

    public StrategicTrajectoryCheckResultVm(
            boolean clear,
            int evaluatedFlightsCount,
            List<TrajectoryConflictDetailVm> conflicts,
            String recommendation,
            List<String> preemptedFlightIds) {
        this(clear, evaluatedFlightsCount, conflicts, recommendation, preemptedFlightIds, false, List.of());
    }
}
