package com.utm.flightops.mission.domain.model;

import java.util.List;

public record BatteryCycleSegmentDomain(
        int segmentIndex,
        int startLegIndex,
        int endLegIndex,
        boolean usesInitialBattery,
        double cumulativeEnergyWh,
        List<Integer> legIndices
) {
}
