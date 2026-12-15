package com.utm.safety.conflict.domain.model;

import java.time.Instant;
import java.util.List;

public record StrategicConflictMatch(
        String conflictingFlightId,
        String conflictingFlightNumber,
        double horizontalDistanceM,
        double verticalDistanceM,
        Instant conflictTime,
        double midLat,
        double midLon,
        double midAltitudeM,
        ConflictSeverity severity,
        String reason,
        boolean blocking,
        String arbitration,
        int candidatePriority,
        int existingPriority
) {
    public record StrategicEvaluation(
            boolean clear,
            int evaluatedFlightsCount,
            List<StrategicConflictMatch> conflicts,
            List<String> preemptedFlightIds,
            String recommendation
    ) {
        public StrategicEvaluation {
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
            preemptedFlightIds = preemptedFlightIds == null ? List.of() : List.copyOf(preemptedFlightIds);
        }
    }
}
