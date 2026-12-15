package com.utm.flightops.fleet.api;

import java.util.List;

public record SingleLegScoringCommand(
        LegEnergySpecInput leg,
        List<DroneScoringCandidateInput> candidates,
        List<String> requiredCapabilities
) {
}
