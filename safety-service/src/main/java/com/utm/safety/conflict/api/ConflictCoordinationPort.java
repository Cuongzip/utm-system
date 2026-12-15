package com.utm.safety.conflict.api;

import java.util.List;
import java.util.Map;

public interface ConflictCoordinationPort {

    List<ActiveConflictSummary> getActiveConflicts();

    void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions,
            boolean pairwiseOnly,
            boolean markForesightApplied);
}
