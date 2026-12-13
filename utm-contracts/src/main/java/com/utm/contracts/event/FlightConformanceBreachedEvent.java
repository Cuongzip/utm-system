package com.utm.contracts.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonGetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FlightConformanceBreachedEvent(
        String eventType,
        String flightId,
        String flightNumber,
        String droneId,
        String hubId,
        String conflictType,
        String alertType,
        String emergencyType,
        String severity,
        String message,
        Double latitude,
        Double longitude,
        Double altitude,
        Double crossTrackErrorM,
        Double verticalErrorM,
        Map<String, Object> metadata,
        Instant occurredAt
) {
    public static final String CONFORMANCE_CONFLICT_BREACHED = "FLIGHT_CONFORMANCE_CONFLICT_BREACHED";
    public static final String CONFORMANCE_EMERGENCY_BREACHED = "FLIGHT_CONFORMANCE_EMERGENCY_BREACHED";
    public static final String CONFORMANCE_RECOVERED = "FLIGHT_CONFORMANCE_RECOVERED";

    public static FlightConformanceBreachedEvent conflictBreach(
            String flightId,
            String flightNumber,
            String droneId,
            String hubId,
            String conflictType,
            String alertType,
            String severity,
            String message,
            Double latitude,
            Double longitude,
            Double altitude,
            Double crossTrackErrorM,
            Double verticalErrorM,
            Map<String, Object> metadata,
            Instant occurredAt) {
        return new FlightConformanceBreachedEvent(
                CONFORMANCE_CONFLICT_BREACHED,
                flightId,
                flightNumber,
                droneId,
                hubId,
                conflictType,
                alertType,
                null,
                severity,
                message,
                latitude,
                longitude,
                altitude,
                crossTrackErrorM,
                verticalErrorM,
                metadata,
                occurredAt != null ? occurredAt : Instant.now()
        );
    }

    public static FlightConformanceBreachedEvent emergencyBreach(
            String flightId,
            String flightNumber,
            String droneId,
            String hubId,
            String emergencyType,
            String severity,
            String message,
            Double latitude,
            Double longitude,
            Double altitude,
            Map<String, Object> detectionData,
            Instant occurredAt) {
        return new FlightConformanceBreachedEvent(
                CONFORMANCE_EMERGENCY_BREACHED,
                flightId,
                flightNumber,
                droneId,
                hubId,
                null,
                null,
                emergencyType,
                severity,
                message,
                latitude,
                longitude,
                altitude,
                null,
                null,
                detectionData,
                occurredAt != null ? occurredAt : Instant.now()
        );
    }

    public static FlightConformanceBreachedEvent recovered(
            String flightId,
            String flightNumber,
            String droneId,
            String reason,
            Instant occurredAt) {
        return new FlightConformanceBreachedEvent(
                CONFORMANCE_RECOVERED,
                flightId,
                flightNumber,
                droneId,
                null,
                null,
                null,
                null,
                null,
                reason,
                null,
                null,
                null,
                null,
                null,
                null,
                occurredAt != null ? occurredAt : Instant.now()
        );
    }

    @JsonCreator
    public static FlightConformanceBreachedEvent fromJson(
            @JsonProperty("eventType") String eventType,
            @JsonProperty("flightId") String flightId,
            @JsonProperty("flightNumber") String flightNumber,
            @JsonProperty("droneId") String droneId,
            @JsonProperty("hubId") String hubId,
            @JsonProperty("conflictType") String conflictType,
            @JsonProperty("alertType") String alertType,
            @JsonProperty("emergencyType") String emergencyType,
            @JsonProperty("severity") String severity,
            @JsonProperty("message") String message,
            @JsonProperty("latitude") Double latitude,
            @JsonProperty("longitude") Double longitude,
            @JsonProperty("altitude") Double altitude,
            @JsonProperty("crossTrackErrorM") Double crossTrackErrorM,
            @JsonProperty("verticalErrorM") Double verticalErrorM,
            @JsonProperty("metadata") Map<String, Object> metadata,
            @JsonProperty("occurredAt") Instant occurredAt,
            @JsonProperty("timestamp") Instant timestamp) {
        return new FlightConformanceBreachedEvent(
                eventType,
                flightId,
                flightNumber,
                droneId,
                hubId,
                conflictType,
                alertType,
                emergencyType,
                severity,
                message,
                latitude,
                longitude,
                altitude,
                crossTrackErrorM,
                verticalErrorM,
                metadata,
                occurredAt != null ? occurredAt : timestamp
        );
    }

    @JsonGetter("timestamp")
    public Instant timestampAlias() {
        return occurredAt;
    }
}
