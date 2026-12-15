package com.utm.flightops.mission.domain.model;

import java.util.List;
import java.util.Map;

public final class RelayAssignmentModels {

    private RelayAssignmentModels() {
    }

    public record RelayCandidateScore(
            String droneId,
            boolean eligible,
            double finalScore
    ) {
    }

    public record RelayAssignmentOutcome(
            Map<Integer, String> assignedDroneIds,
            Map<Integer, DroneEnergyProfile> assignedDrones,
            Map<Integer, Double> expectedInitialBatteryPcts,
            List<Integer> uncoveredLegIndices
    ) {

        public boolean isComplete() {
            return uncoveredLegIndices == null || uncoveredLegIndices.isEmpty();
        }
    }
}
