package com.utm.connectivity.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FlightWaypointBriefVm(
        Integer sequence,
        String name,
        Double latitude,
        Double longitude,
        Double altitude,
        Double speedToWaypoint,
        Integer hoverDurationSec
) {
}
