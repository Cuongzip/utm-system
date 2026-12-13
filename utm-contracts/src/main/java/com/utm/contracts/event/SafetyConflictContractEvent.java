package com.utm.contracts.event;

import java.time.Instant;

public record SafetyConflictContractEvent(
        String eventType,
        String conflictId,
        String primaryFlightId,
        String secondaryFlightId,
        String conflictType,
        String severity,
        String status,
        Double horizontalDistanceM,
        Double verticalDistanceM,
        Instant occurredAt
) {
    public static final String CONFLICT_DETECTED = "CONFLICT_DETECTED";
    public static final String CONFLICT_RESOLVED = "CONFLICT_RESOLVED";
    public static final String CONFLICT_ESCALATED = "CONFLICT_ESCALATED";
}
