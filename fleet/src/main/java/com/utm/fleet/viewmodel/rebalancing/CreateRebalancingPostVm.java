package com.utm.fleet.viewmodel.rebalancing;

public record CreateRebalancingPostVm(
        String sourceHubId,
        String targetHubId,
        String droneId,
        Boolean autoApprove
) {
}
