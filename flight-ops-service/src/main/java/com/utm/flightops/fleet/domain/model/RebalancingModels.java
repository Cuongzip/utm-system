package com.utm.flightops.fleet.domain.model;

import java.util.List;

public record RebalancingModels() {

    public record NeedyHubDemand(
            HubProfile hub,
            int availableDrones,
            int effectiveAvailable,
            int netDeficit) {
    }

    public record DonorHubSupply(
            HubProfile hub,
            int availableDrones,
            List<DroneCandidateProfile> unreservedAvailable,
            int surplus) {
    }

    public record PlannedRebalanceTransfer(
            int donorIndex,
            int needyIndex,
            String droneId,
            double distanceMeters,
            int priority) {
    }
}
