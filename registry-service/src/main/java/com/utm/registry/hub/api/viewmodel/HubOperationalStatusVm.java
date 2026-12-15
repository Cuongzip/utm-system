package com.utm.registry.hub.api.viewmodel;

import com.utm.registry.hub.domain.model.HubStatus;

import java.time.ZonedDateTime;

public record HubOperationalStatusVm(
        String id,
        String code,
        String name,
        HubStatus status,
        int maxSimultaneousDrones,
        int stationedDronesCount,
        int activeFlightsCount,
        int availableCapacity,
        double utilizationPct,
        ZonedDateTime evaluatedAt
) {
}
