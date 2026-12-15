package com.utm.flightops.fleet.api.viewmodel.rebalancing;

import java.time.ZonedDateTime;

public record RebalancingTaskVm(
        String id,
        String sourceHubId,
        String targetHubId,
        String droneId,
        String repositioningMissionId,
        String repositioningFlightId,
        String trigger,
        RebalancingRuleVm rule,
        String status,
        int priority,
        String approvedBy,
        ZonedDateTime approvedAt,
        ZonedDateTime startedAt,
        ZonedDateTime completedAt,
        String cancelledReason,
        String failureReason,
        ZonedDateTime createdOn
) {
}
