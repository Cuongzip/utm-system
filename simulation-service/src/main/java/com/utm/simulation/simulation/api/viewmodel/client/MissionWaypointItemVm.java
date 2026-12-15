package com.utm.simulation.simulation.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MissionWaypointItemVm(
        Integer sequence,
        Double latitude,
        Double longitude,
        Double altitude,
        Double speedToWaypoint,
        Integer hoverDurationSec,
        Double headingAtWaypoint
) {
}
