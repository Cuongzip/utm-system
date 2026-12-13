package com.utm.contracts.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonGetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FlightLifecycleContractEvent(
        String eventType,
        String flightId,
        String flightNumber,
        String missionId,
        String executionId,
        Integer legIndex,
        Integer totalLegs,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String actualLandingHubId,
        String status,
        Integer waypointIndex,
        Double durationHours,
        String reason,
        Instant occurredAt,
        Double endingBatteryPct,
        String stopoverType,
        Boolean waitForConfirmation,
        Double cruisingAltitudeM,
        List<List<Double>> plannedRouteCoordinates,
        List<WaypointSummary> waypoints
) {
    public static final String FLIGHT_CREATED = "FLIGHT_CREATED";
    public static final String FLIGHT_UPDATED = "FLIGHT_UPDATED";
    public static final String FLIGHT_AUTHORIZED = "FLIGHT_AUTHORIZED";
    public static final String FLIGHT_STARTED = "FLIGHT_STARTED";
    public static final String FLIGHT_WAYPOINT_REACHED = "FLIGHT_WAYPOINT_REACHED";
    public static final String FLIGHT_DIVERTED = "FLIGHT_DIVERTED";
    public static final String FLIGHT_EMERGENCY_LANDING = "FLIGHT_EMERGENCY_LANDING";
    public static final String FLIGHT_COMPLETED = "FLIGHT_COMPLETED";
    public static final String FLIGHT_CANCELLED = "FLIGHT_CANCELLED";
    public static final String FLIGHT_REJECTED = "FLIGHT_REJECTED";

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WaypointSummary(
            Integer sequence,
            String name,
            Double latitude,
            Double longitude,
            Double altitude
    ) {
    }

    public FlightLifecycleContractEvent(
            String eventType,
            String flightId,
            String flightNumber,
            String missionId,
            String executionId,
            Integer legIndex,
            Integer totalLegs,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String actualLandingHubId,
            String status,
            Integer waypointIndex,
            Double durationHours,
            String reason,
            Instant occurredAt,
            Double endingBatteryPct,
            String stopoverType,
            Boolean waitForConfirmation
    ) {
        this(
                eventType,
                flightId,
                flightNumber,
                missionId,
                executionId,
                legIndex,
                totalLegs,
                droneId,
                departureHubId,
                arrivalHubId,
                actualLandingHubId,
                status,
                waypointIndex,
                durationHours,
                reason,
                occurredAt,
                endingBatteryPct,
                stopoverType,
                waitForConfirmation,
                null,
                null,
                null
        );
    }

    @JsonCreator
    public static FlightLifecycleContractEvent fromJson(
            @JsonProperty("eventType") String eventType,
            @JsonProperty("flightId") String flightId,
            @JsonProperty("flightNumber") String flightNumber,
            @JsonProperty("missionId") String missionId,
            @JsonProperty("executionId") String executionId,
            @JsonProperty("legIndex") Integer legIndex,
            @JsonProperty("totalLegs") Integer totalLegs,
            @JsonProperty("droneId") String droneId,
            @JsonProperty("departureHubId") String departureHubId,
            @JsonProperty("arrivalHubId") String arrivalHubId,
            @JsonProperty("actualLandingHubId") String actualLandingHubId,
            @JsonProperty("status") String status,
            @JsonProperty("waypointIndex") Integer waypointIndex,
            @JsonProperty("durationHours") Double durationHours,
            @JsonProperty("reason") String reason,
            @JsonProperty("occurredAt") Instant occurredAt,
            @JsonProperty("timestamp") Instant timestamp,
            @JsonProperty("endingBatteryPct") Double endingBatteryPct,
            @JsonProperty("stopoverType") String stopoverType,
            @JsonProperty("waitForConfirmation") Boolean waitForConfirmation,
            @JsonProperty("cruisingAltitudeM") Double cruisingAltitudeM,
            @JsonProperty("plannedRouteCoordinates") List<List<Double>> plannedRouteCoordinates,
            @JsonProperty("waypoints") List<WaypointSummary> waypoints) {
        return new FlightLifecycleContractEvent(
                eventType,
                flightId,
                flightNumber,
                missionId,
                executionId,
                legIndex,
                totalLegs,
                droneId,
                departureHubId,
                arrivalHubId,
                actualLandingHubId,
                status,
                waypointIndex,
                durationHours,
                reason,
                occurredAt != null ? occurredAt : timestamp,
                endingBatteryPct,
                stopoverType,
                waitForConfirmation,
                cruisingAltitudeM,
                plannedRouteCoordinates,
                waypoints
        );
    }

    @JsonGetter("timestamp")
    public Instant timestampAlias() {
        return occurredAt;
    }
}
