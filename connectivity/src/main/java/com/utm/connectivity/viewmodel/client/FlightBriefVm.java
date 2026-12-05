package com.utm.connectivity.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FlightBriefVm(
        String id,
        String flightNumber,
        String droneId,
        String status,
        Double cruisingAltitudeM,
        GeoJsonLineStringBriefVm plannedRoute,
        List<FlightWaypointBriefVm> waypoints
) {
}
