package com.utm.flightops.flight.api;

import java.time.ZonedDateTime;
import java.util.List;

public record CreateFlightCommand(
        String flightNumber,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String pilotId,
        ZonedDateTime scheduledDeparture,
        ZonedDateTime scheduledArrival,
        Double cruisingAltitudeM,
        String notes,
        String executionId,
        List<List<Double>> plannedRouteCoordinates,
        List<FlightWaypointInput> waypoints,
        String missionId,
        Integer legIndex,
        Integer totalLegs,
        String dependsOnFlightId,
        Double payloadWeightKg,
        Double expectedInitialBatteryPct,
        Integer minimumTurnaroundMinutes,
        String arrivalStopoverType,
        String flightType,
        String operationMode,
        String operationCategory,
        String vlosMode,
        String lostC2LinkProcedure,
        Integer priority,
        Boolean specialOperation
) {
}
