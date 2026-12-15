package com.utm.safety.conflict.api;

public record ActiveConflictSummary(
        String id,
        String primaryFlightId,
        String secondaryFlightId,
        String conflictType,
        String severity,
        String status
) {
}
