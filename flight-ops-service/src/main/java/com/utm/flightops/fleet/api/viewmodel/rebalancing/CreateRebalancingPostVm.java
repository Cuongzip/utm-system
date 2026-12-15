package com.utm.flightops.fleet.api.viewmodel.rebalancing;

public record CreateRebalancingPostVm(
        String sourceHubId,
        String targetHubId,
        String droneId,
        Boolean autoApprove
) {
}
