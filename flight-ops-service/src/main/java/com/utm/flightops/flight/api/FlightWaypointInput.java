package com.utm.flightops.flight.api;

import java.util.Map;

public record FlightWaypointInput(
        Integer sequence,
        String name,
        Double latitude,
        Double longitude,
        Double altitude,
        Map<String, Object> actions,
        Map<String, Object> conditions,
        String waypointType,
        String hubId,
        String stopoverType,
        Double speedToWaypoint,
        Double headingAtWaypoint,
        Double turnRadius,
        Integer hoverDurationSec,
        Boolean waitForConfirmation,
        Double payloadDeltaKg
) {
}
