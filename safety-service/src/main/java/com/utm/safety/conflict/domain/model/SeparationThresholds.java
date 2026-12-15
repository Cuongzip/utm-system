package com.utm.safety.conflict.domain.model;

public record SeparationThresholds(
        double horizontalThresholdM,
        double verticalThresholdM,
        double criticalHorizontalM,
        double criticalVerticalM,
        double predictedTcpaMaxSec,
        double predictedMaxDistanceM,
        double acasRaTcpaSec,
        double acasRaMaxDistanceM,
        double sumHorizZScore,
        double sumVertZScore,
        int daaPersistenceM,
        int daaPersistenceN,
        double daaPersistenceTimeSec,
        double daaHysteresisTimeSec
) {
    public static SeparationThresholds defaults() {
        return new SeparationThresholds(
                150.0, 30.0, 50.0, 15.0,
                90.0, 1000.0, 18.0, 500.0,
                1.5, 0.75, 2, 4, 4.0, 5.0);
    }
}
