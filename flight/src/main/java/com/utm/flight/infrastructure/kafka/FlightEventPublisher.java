package com.utm.flight.infrastructure.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent.WaypointSummary;
import com.utm.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flight.domain.model.ConformanceStatus;
import com.utm.flight.domain.model.FlightWaypoint;
import com.utm.flight.infrastructure.config.OptionalBeanProvider;
import com.utm.flight.infrastructure.persistence.entity.Flight;
import com.utm.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@Slf4j
public class FlightEventPublisher {

    private static final String AGGREGATE_TYPE = "Flight";
    private static final String DEFAULT_TOPIC = "utm.flight.events";

    private final OutboxPublisher outboxPublisher;
    private final ObjectMapper objectMapper;
    private final String flightEventsTopic;

    public FlightEventPublisher(
            OutboxPublisher outboxPublisher,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            @Value("${utm.kafka.topic.flight-events:utm.flight.events}") String flightEventsTopic) {
        this.outboxPublisher = Objects.requireNonNull(outboxPublisher, "outboxPublisher must not be null");
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
        this.flightEventsTopic = (flightEventsTopic != null && !flightEventsTopic.isBlank())
                ? flightEventsTopic
                : DEFAULT_TOPIC;
    }

    public static FlightEventPublisher createForTest(OutboxPublisher outboxPublisher, ObjectMapper objectMapper) {
        return new FlightEventPublisher(outboxPublisher, OptionalBeanProvider.of(objectMapper), DEFAULT_TOPIC);
    }

    public void publish(
            String eventType,
            Flight flight,
            String actualLandingHubId,
            Integer waypointIndex,
            String reason) {
        publish(eventType, flight, actualLandingHubId, waypointIndex, reason, null);
    }

    public void publish(
            String eventType,
            Flight flight,
            String actualLandingHubId,
            Integer waypointIndex,
            String reason,
            Boolean waitForConfirmation) {
        if (flight == null || outboxPublisher == null) {
            return;
        }

        Double durationHours = null;
        if (flight.getActualDeparture() != null && flight.getActualArrival() != null) {
            long seconds = Math.max(0L, Duration.between(flight.getActualDeparture(), flight.getActualArrival()).getSeconds());
            durationHours = Math.round((seconds / 3600.0) * 1000.0) / 1000.0;
        }

        List<List<Double>> routeCoords = (flight.getPlannedRoute() != null
                && flight.getPlannedRoute().coordinates() != null
                && !flight.getPlannedRoute().coordinates().isEmpty())
                ? flight.getPlannedRoute().coordinates()
                : null;

        List<WaypointSummary> waypointSummaries = extractWaypointSummaries(flight.getWaypoints());

        FlightLifecycleContractEvent event = new FlightLifecycleContractEvent(
                eventType,
                flight.getId(),
                flight.getFlightNumber(),
                flight.getMissionId(),
                flight.getExecutionId(),
                flight.getLegIndex(),
                flight.getTotalLegs(),
                flight.getDroneId(),
                flight.getDepartureHubId(),
                flight.getArrivalHubId(),
                actualLandingHubId != null ? actualLandingHubId : flight.getArrivalHubId(),
                flight.getStatus() != null ? flight.getStatus().getValue() : null,
                waypointIndex,
                durationHours,
                reason,
                Instant.now(),
                flight.getEndingBatteryPct(),
                flight.getArrivalStopoverType(),
                waitForConfirmation,
                flight.getCruisingAltitudeM(),
                routeCoords,
                waypointSummaries);

        String key = flight.getExecutionId() != null && !flight.getExecutionId().isBlank()
                ? flight.getExecutionId()
                : flight.getId();

        publishOutbox(key, eventType, event);
    }

    public void publishConformanceConflictBreach(
            Flight flight,
            FlightConformance conformance,
            TelemetryBriefVm telemetry,
            String message,
            String conflictType,
            String alertType) {
        if (flight == null || conformance == null || outboxPublisher == null) {
            return;
        }
        String severity = conformance.getStatus() == ConformanceStatus.CONTINGENT ? "critical" : "high";
        String resolvedConflictType = (conflictType != null && !conflictType.isBlank())
                ? conflictType
                : "geofence_violation";
        Double lat = telemetry != null && telemetry.latitude() != null
                ? telemetry.latitude()
                : conformance.getCurrentLatitude();
        Double lon = telemetry != null && telemetry.longitude() != null
                ? telemetry.longitude()
                : conformance.getCurrentLongitude();
        Double alt = telemetry != null && telemetry.getEffectiveAltitudeAgl() != null
                ? telemetry.getEffectiveAltitudeAgl()
                : conformance.getCurrentAltitude();

        Map<String, Object> metadata = new LinkedHashMap<>();
        if (alertType != null && !alertType.isBlank()) {
            metadata.put("alertType", alertType);
        }
        if (flight.getDroneId() != null && !flight.getDroneId().isBlank()) {
            metadata.put("droneId", flight.getDroneId());
        }
        if (flight.getFlightNumber() != null && !flight.getFlightNumber().isBlank()) {
            metadata.put("flightNumber", flight.getFlightNumber());
        }

        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.conflictBreach(
                flight.getId(),
                flight.getFlightNumber(),
                flight.getDroneId(),
                flight.getDepartureHubId(),
                resolvedConflictType,
                alertType,
                severity,
                message,
                lat,
                lon,
                alt,
                conformance.getCrossTrackErrorM(),
                conformance.getVerticalErrorM(),
                metadata.isEmpty() ? null : metadata,
                Instant.now());
        publishOutbox(flight.getId(), FlightConformanceBreachedEvent.CONFORMANCE_CONFLICT_BREACHED, event);
    }

    public void publishConformanceResolved(Flight flight, String reason) {
        if (flight == null || flight.getId() == null || flight.getId().isBlank() || outboxPublisher == null) {
            return;
        }
        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.recovered(
                flight.getId(),
                flight.getFlightNumber(),
                flight.getDroneId(),
                reason != null && !reason.isBlank() ? reason : "Flight returned to 4D corridor conformance",
                Instant.now());
        publishOutbox(flight.getId(), FlightConformanceBreachedEvent.CONFORMANCE_RECOVERED, event);
    }

    public void publishConformanceResolved(String flightId, String reason) {
        if (flightId == null || flightId.isBlank() || outboxPublisher == null) {
            return;
        }
        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.recovered(
                flightId.trim(),
                null,
                null,
                reason != null && !reason.isBlank() ? reason : "Flight returned to 4D corridor conformance",
                Instant.now());
        publishOutbox(flightId.trim(), FlightConformanceBreachedEvent.CONFORMANCE_RECOVERED, event);
    }

    public void publishConformanceEmergencyBreach(
            Flight flight,
            String emergencyType,
            String severity,
            String message,
            TelemetryBriefVm telemetry,
            Object detectionData) {
        if (flight == null || emergencyType == null || emergencyType.isBlank() || outboxPublisher == null) {
            return;
        }
        Double lat = telemetry != null ? telemetry.latitude() : null;
        Double lon = telemetry != null ? telemetry.longitude() : null;
        Double alt = telemetry != null ? telemetry.getEffectiveAltitudeAgl() : null;

        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.emergencyBreach(
                flight.getId(),
                flight.getFlightNumber(),
                flight.getDroneId(),
                flight.getDepartureHubId(),
                emergencyType,
                severity != null ? severity : "CRITICAL",
                message != null ? message : "Emergency incident reported by flight conformance watchdog",
                lat,
                lon,
                alt,
                toMetadataMap(detectionData),
                Instant.now());
        publishOutbox(flight.getId(), FlightConformanceBreachedEvent.CONFORMANCE_EMERGENCY_BREACHED, event);
    }

    private void publishOutbox(String aggregateId, String eventType, Object event) {
        String key = (aggregateId != null && !aggregateId.isBlank()) ? aggregateId : "unknown";
        try {
            String payload = objectMapper.writeValueAsString(event);
            outboxPublisher.publish(OutboxEvent.pending(AGGREGATE_TYPE, key, eventType, flightEventsTopic, payload));
            log.debug("Persisted outbox event {} for aggregate {} on topic {}", eventType, key, flightEventsTopic);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize outbox event " + eventType + " for " + key, ex);
        }
    }

    private static List<WaypointSummary> extractWaypointSummaries(List<FlightWaypoint> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return null;
        }
        List<WaypointSummary> summaries = waypoints.stream()
                .filter(Objects::nonNull)
                .filter(wp -> wp.latitude() != null && wp.longitude() != null)
                .map(wp -> new WaypointSummary(wp.sequence(), wp.name(), wp.latitude(), wp.longitude(), wp.altitude()))
                .toList();
        return summaries.isEmpty() ? null : summaries;
    }

    private static Map<String, Object> toMetadataMap(Object detectionData) {
        if (detectionData == null) {
            return null;
        }
        if (detectionData instanceof Map<?, ?> rawMap) {
            Map<String, Object> normalized = new LinkedHashMap<>();
            rawMap.forEach((k, v) -> {
                if (k != null) {
                    normalized.put(String.valueOf(k), v);
                }
            });
            return normalized;
        }
        return Map.of("detail", detectionData);
    }
}
