package com.utm.simulation.simulation.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MissionSimulationVm(
        String id,
        String droneId,
        List<MissionWaypointItemVm> waypoints
) {
}
