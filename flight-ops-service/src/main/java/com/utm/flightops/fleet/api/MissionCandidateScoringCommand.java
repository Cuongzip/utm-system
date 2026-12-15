package com.utm.flightops.fleet.api;

import java.util.List;

public record MissionCandidateScoringCommand(
        String departureHubId,
        Double missionPayloadKg,
        List<LegEnergySpecInput> legs,
        List<DroneScoringCandidateInput> candidates,
        List<String> requiredCapabilities
) {
}
