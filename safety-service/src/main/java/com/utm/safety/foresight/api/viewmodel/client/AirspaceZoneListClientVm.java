package com.utm.safety.foresight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceZoneListClientVm(
        List<AirspaceZoneClientVm> items,
        long total
) {
}
