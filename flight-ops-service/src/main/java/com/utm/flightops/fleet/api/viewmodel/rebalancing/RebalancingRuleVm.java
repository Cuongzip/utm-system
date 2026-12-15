package com.utm.flightops.fleet.api.viewmodel.rebalancing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RebalancingRuleVm(
        String type,
        String condition,
        Integer threshold,
        Integer actualValue
) {
}
