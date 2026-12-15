package com.utm.flightops.flight.application;

import java.util.List;
import java.util.Map;

public record TrajectoryDeconflictionResult(
        boolean clear,
        int evaluatedFlightsCount,
        List<Map<String, Object>> conflicts,
        String recommendation,
        List<String> preemptedFlightIds
) {
    public TrajectoryDeconflictionResult {
        conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        preemptedFlightIds = preemptedFlightIds == null ? List.of() : List.copyOf(preemptedFlightIds);
    }

    public TrajectoryDeconflictionResult(
            boolean clear,
            int evaluatedFlightsCount,
            List<Map<String, Object>> conflicts,
            String recommendation
    ) {
        this(clear, evaluatedFlightsCount, conflicts, recommendation, List.of());
    }
}
