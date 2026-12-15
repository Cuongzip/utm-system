package com.utm.flightops.fleet.domain.model;

public record DroneScoreBreakdown(
        double proximity,
        double battery,
        double capability,
        double utilization,
        double maintenance) {

    public static final DroneScoreBreakdown ZERO = new DroneScoreBreakdown(0, 0, 0, 0, 0);
}
