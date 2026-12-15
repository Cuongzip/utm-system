package com.utm.registry.hub.application;

import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.registry.hub.infrastructure.persistence.entity.HubActiveFlightProjection;
import com.utm.registry.hub.infrastructure.persistence.repository.HubActiveFlightProjectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class HubFlightProjectionHandler {

    private static final Set<String> HANDLED_EVENT_TYPES = Set.of(
            FlightLifecycleContractEvent.FLIGHT_CREATED,
            FlightLifecycleContractEvent.FLIGHT_UPDATED,
            FlightLifecycleContractEvent.FLIGHT_AUTHORIZED,
            FlightLifecycleContractEvent.FLIGHT_STARTED,
            FlightLifecycleContractEvent.FLIGHT_DIVERTED,
            FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING,
            FlightLifecycleContractEvent.FLIGHT_COMPLETED,
            FlightLifecycleContractEvent.FLIGHT_CANCELLED,
            FlightLifecycleContractEvent.FLIGHT_REJECTED
    );

    private static final Set<String> ALLOWED_STATUSES = Set.of(
            "PLANNED", "SCHEDULED", "AUTHORIZED", "ACTIVE", "DIVERTED",
            "EMERGENCY_LANDING", "COMPLETED", "CANCELLED"
    );

    private final HubActiveFlightProjectionRepository projectionRepository;

    @Transactional
    public void handle(FlightLifecycleContractEvent event) {
        if (event == null || event.flightId() == null || event.flightId().isBlank() || event.eventType() == null) {
            return;
        }
        String eventType = event.eventType().trim();
        if (!HANDLED_EVENT_TYPES.contains(eventType)) {
            return;
        }

        String flightId = event.flightId().trim();
        ZonedDateTime eventTime = event.occurredAt() != null
                ? event.occurredAt().atZone(ZoneOffset.UTC)
                : ZonedDateTime.now(ZoneOffset.UTC);

        HubActiveFlightProjection projection = projectionRepository.findById(flightId)
                .orElseGet(() -> HubActiveFlightProjection.builder().flightId(flightId).build());

        if (projection.getLastEventAt() != null && eventTime.isBefore(projection.getLastEventAt())) {
            log.debug("Ignoring stale flight event {} for flight {} (eventTime={} < lastEventAt={})",
                    eventType, flightId, eventTime, projection.getLastEventAt());
            return;
        }

        String resolvedStatus = resolveStatus(eventType, event.status());
        if (event.flightNumber() != null && !event.flightNumber().isBlank()) {
            projection.setFlightNumber(event.flightNumber().trim());
        }
        if (event.droneId() != null && !event.droneId().isBlank()) {
            projection.setDroneId(event.droneId().trim());
        }
        if (event.departureHubId() != null && !event.departureHubId().isBlank()) {
            projection.setDepartureHubId(event.departureHubId().trim());
        }
        if (event.arrivalHubId() != null && !event.arrivalHubId().isBlank()) {
            projection.setArrivalHubId(event.arrivalHubId().trim());
        }
        projection.setStatus(resolvedStatus);
        projection.setLastEventAt(eventTime);

        projectionRepository.save(projection);
        log.debug("Projected flight {} into hub_active_flight_projection (status={})", flightId, resolvedStatus);
    }

    private static String resolveStatus(String eventType, String rawStatus) {
        if (rawStatus != null && !rawStatus.isBlank()) {
            String normalized = rawStatus.trim().toUpperCase(Locale.ROOT);
            if (ALLOWED_STATUSES.contains(normalized)) {
                return normalized;
            }
        }
        return switch (eventType) {
            case FlightLifecycleContractEvent.FLIGHT_CREATED,
                 FlightLifecycleContractEvent.FLIGHT_UPDATED -> "SCHEDULED";
            case FlightLifecycleContractEvent.FLIGHT_AUTHORIZED -> "AUTHORIZED";
            case FlightLifecycleContractEvent.FLIGHT_STARTED -> "ACTIVE";
            case FlightLifecycleContractEvent.FLIGHT_DIVERTED -> "DIVERTED";
            case FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING -> "EMERGENCY_LANDING";
            case FlightLifecycleContractEvent.FLIGHT_COMPLETED -> "COMPLETED";
            case FlightLifecycleContractEvent.FLIGHT_CANCELLED,
                 FlightLifecycleContractEvent.FLIGHT_REJECTED -> "CANCELLED";
            default -> "SCHEDULED";
        };
    }
}
