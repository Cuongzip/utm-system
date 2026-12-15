package com.utm.flightops.fleet.domain.model;

public record ScoredDroneCandidate(
        DroneCandidateProfile drone,
        DroneScoreBreakdown scores,
        double finalScore,
        boolean eligible,
        IneligibilityReason ineligibilityReason) {
}
