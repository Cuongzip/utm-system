package com.utm.flightops.fleet.domain.model;

import java.util.List;

public record MissionScoringRequest(
        String departureHubId,
        Double departureLatitude,
        Double departureLongitude,
        Double estimatedDistanceM,
        Integer estimatedDurationSec,
        Double requiredPayloadKg,
        List<String> requiredCapabilities) {
}
