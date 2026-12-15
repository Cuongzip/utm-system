package com.utm.flightops.flight.api;

import java.util.Optional;

public interface MissionLookupSpi {

    Optional<MissionLookupSummary> getMissionById(String missionId);

    default Optional<String> getExecutionStatus(String executionId) {
        return Optional.empty();
    }
}
