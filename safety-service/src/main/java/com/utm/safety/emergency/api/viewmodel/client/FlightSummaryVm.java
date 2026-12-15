package com.utm.safety.emergency.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FlightSummaryVm(
        String id,
        String flightNumber,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String status,
        String lostC2LinkProcedure,
        String populationDensityClass,
        Double groundRiskBufferM,
        String sailLevel,
        String operationCategory,
        Double cruisingAltitudeM,
        String flightType,
        GeoJsonLineStringClientVm plannedRoute
) {
    public FlightSummaryVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String status) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status,
                null, null, null, null, null, null, null, null);
    }

    public FlightSummaryVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String status,
            String lostC2LinkProcedure,
            String populationDensityClass,
            Double groundRiskBufferM,
            String sailLevel,
            String operationCategory,
            Double cruisingAltitudeM,
            String flightType) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status,
                lostC2LinkProcedure, populationDensityClass, groundRiskBufferM, sailLevel,
                operationCategory, cruisingAltitudeM, flightType, null);
    }
}
