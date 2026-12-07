package com.utm.conflict.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FlightBriefVm(
        String id,
        String flightNumber,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String status,
        Double cruisingAltitudeM,
        ZonedDateTime scheduledDeparture,
        ZonedDateTime scheduledArrival,
        GeoJsonLineStringVm plannedRoute,
        Double corridorRadiusM,
        Double altitudeBufferM,
        Integer priority,
        Boolean specialOperation,
        ZonedDateTime createdOn,
        String flightType,
        GeoJsonLineStringVm contingencyRoute
) {
    public FlightBriefVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String status,
            Double cruisingAltitudeM,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            GeoJsonLineStringVm plannedRoute,
            Double corridorRadiusM,
            Double altitudeBufferM,
            Integer priority,
            Boolean specialOperation,
            ZonedDateTime createdOn,
            String flightType) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status, cruisingAltitudeM,
                scheduledDeparture, scheduledArrival, plannedRoute, corridorRadiusM, altitudeBufferM,
                priority, specialOperation, createdOn, flightType, null);
    }

    public FlightBriefVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String status,
            Double cruisingAltitudeM,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            GeoJsonLineStringVm plannedRoute,
            Double corridorRadiusM,
            Double altitudeBufferM,
            Integer priority,
            Boolean specialOperation,
            ZonedDateTime createdOn) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status, cruisingAltitudeM,
                scheduledDeparture, scheduledArrival, plannedRoute, corridorRadiusM, altitudeBufferM,
                priority, specialOperation, createdOn, null, null);
    }

    public FlightBriefVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String status,
            Double cruisingAltitudeM,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            GeoJsonLineStringVm plannedRoute) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, status, cruisingAltitudeM,
                scheduledDeparture, scheduledArrival, plannedRoute, null, null, 0, Boolean.FALSE, null, null, null);
    }

    public FlightBriefVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String status,
            Double cruisingAltitudeM,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            GeoJsonLineStringVm plannedRoute) {
        this(id, flightNumber, droneId, departureHubId, null, status, cruisingAltitudeM,
                scheduledDeparture, scheduledArrival, plannedRoute, null, null, 0, Boolean.FALSE, null, null, null);
    }

    public FlightBriefVm(String id, String flightNumber, String droneId, String departureHubId) {
        this(id, flightNumber, droneId, departureHubId, null, null, null, null, null, null,
                null, null, 0, Boolean.FALSE, null, null, null);
    }
}
