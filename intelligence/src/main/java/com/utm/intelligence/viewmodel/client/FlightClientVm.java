package com.utm.intelligence.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FlightClientVm(
        String id,
        String flightNumber,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String status,
        Double cruisingAltitudeM,
        Double maxAltitudeM,
        GeoJsonRouteVm plannedRoute,
        String flightType
) {
    public FlightClientVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String status,
            Double cruisingAltitudeM,
            Double maxAltitudeM,
            GeoJsonRouteVm plannedRoute
    ) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status,
                cruisingAltitudeM, maxAltitudeM, plannedRoute, null);
    }
}
