package com.utm.flightops.fleet.domain.model;

import java.time.ZonedDateTime;
import java.util.List;

public record DroneCandidateProfile(
        String id,
        String registrationNumber,
        String status,
        String currentHubId,
        String homeHubId,
        Double maxPayloadKg,
        Double maxRangeM,
        Double batteryHealthPct,
        Double totalFlightHours,
        List<String> capabilities,
        ZonedDateTime nextMaintenance) {

    public String effectiveHubId() {
        return currentHubId != null && !currentHubId.isBlank() ? currentHubId : homeHubId;
    }
}
