package com.utm.fleet.viewmodel.rebalancing;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.fleet.viewmodel.client.DroneClientVm;
import com.utm.fleet.viewmodel.overview.HubFleetStatusVm;

public record RebalancingRecommendationVm(
        HubFleetStatusVm sourceHub,
        HubFleetStatusVm targetHub,
        DroneClientVm recommendedDrone,
        String trigger,
        int priority,
        String reason,
        LocalizedMessageVm reasonMessage
) {
    public RebalancingRecommendationVm(
            HubFleetStatusVm sourceHub,
            HubFleetStatusVm targetHub,
            DroneClientVm recommendedDrone,
            String trigger,
            int priority,
            String reason
    ) {
        this(sourceHub, targetHub, recommendedDrone, trigger, priority, reason, null);
    }
}
