package com.utm.safety.foresight.api.viewmodel.client;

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
        String flightType,
        Integer priority,
        Boolean specialOperation,
        GeoJsonRouteVm contingencyRoute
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
            GeoJsonRouteVm plannedRoute,
            String flightType,
            Integer priority,
            Boolean specialOperation
    ) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status,
                cruisingAltitudeM, maxAltitudeM, plannedRoute, flightType, priority, specialOperation, null);
    }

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
                cruisingAltitudeM, maxAltitudeM, plannedRoute, null, null, null, null);
    }

    public FlightClientVm(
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
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status,
                cruisingAltitudeM, maxAltitudeM, plannedRoute, flightType, null, null, null);
    }
}
