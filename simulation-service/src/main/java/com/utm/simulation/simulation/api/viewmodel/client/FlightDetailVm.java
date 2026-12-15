package com.utm.simulation.simulation.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Details of flight retrieved from flight service")
public record FlightDetailVm(
        String id,
        String flightNumber,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        Double cruisingAltitudeM,
        GeoJsonLineStringVm plannedRoute,
        Integer totalWaypoints,
        List<WaypointVm> waypoints,
        String status,
        String lostC2LinkProcedure) {

    public FlightDetailVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            Double cruisingAltitudeM,
            GeoJsonLineStringVm plannedRoute,
            Integer totalWaypoints,
            List<WaypointVm> waypoints,
            String status) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, cruisingAltitudeM, plannedRoute,
                totalWaypoints, waypoints, status, null);
    }

    public FlightDetailVm(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            Double cruisingAltitudeM,
            GeoJsonLineStringVm plannedRoute,
            Integer totalWaypoints,
            List<WaypointVm> waypoints) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, cruisingAltitudeM, plannedRoute,
                totalWaypoints, waypoints, null, null);
    }
}
