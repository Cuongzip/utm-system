package com.utm.flightops.fleet.domain.model;

public record ScoringWeights(
        double proximity,
        double battery,
        double capability,
        double utilization,
        double maintenance) {

    public static ScoringWeights balancedDefault() {
        return new ScoringWeights(0.25, 0.20, 0.25, 0.15, 0.15);
    }
}
