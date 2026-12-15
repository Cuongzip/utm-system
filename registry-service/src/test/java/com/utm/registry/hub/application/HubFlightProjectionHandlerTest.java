package com.utm.registry.hub.application;

import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.registry.hub.infrastructure.persistence.entity.HubActiveFlightProjection;
import com.utm.registry.hub.infrastructure.persistence.repository.HubActiveFlightProjectionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: HubFlightProjectionHandler")
class HubFlightProjectionHandlerTest {

    @Mock
    private HubActiveFlightProjectionRepository projectionRepository;

    @InjectMocks
    private HubFlightProjectionHandler handler;

    @Test
    @DisplayName("Should upsert active flight projection in UPPER_SNAKE_CASE on FLIGHT_STARTED")
    void handle_flightStarted_upsertsActiveProjection() {
        Instant occurredAt = Instant.parse("2026-12-13T11:00:00Z");
        FlightLifecycleContractEvent event = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_STARTED,
                "flight-1", "FL-001", null, null, null, null,
                "drone-1", "hub-dep", "hub-arr", "hub-arr", "active",
                null, null, null, occurredAt, null, null, null);
        when(projectionRepository.findById("flight-1")).thenReturn(Optional.empty());

        handler.handle(event);

        ArgumentCaptor<HubActiveFlightProjection> captor = ArgumentCaptor.forClass(HubActiveFlightProjection.class);
        verify(projectionRepository).save(captor.capture());
        HubActiveFlightProjection saved = captor.getValue();
        assertThat(saved.getFlightId()).isEqualTo("flight-1");
        assertThat(saved.getDepartureHubId()).isEqualTo("hub-dep");
        assertThat(saved.getArrivalHubId()).isEqualTo("hub-arr");
        assertThat(saved.getStatus()).isEqualTo("ACTIVE");
        assertThat(saved.getLastEventAt()).isEqualTo(occurredAt.atZone(ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Should ignore out-of-order stale lifecycle events older than lastEventAt")
    void handle_staleEvent_ignoresUpdate() {
        Instant newer = Instant.parse("2026-12-13T11:10:00Z");
        Instant older = Instant.parse("2026-12-13T11:05:00Z");
        HubActiveFlightProjection existing = HubActiveFlightProjection.builder()
                .flightId("flight-1")
                .status("COMPLETED")
                .lastEventAt(newer.atZone(ZoneOffset.UTC))
                .build();
        when(projectionRepository.findById("flight-1")).thenReturn(Optional.of(existing));

        FlightLifecycleContractEvent staleStart = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_STARTED,
                "flight-1", "FL-001", null, null, null, null,
                "drone-1", "hub-dep", "hub-arr", "hub-arr", "active",
                null, null, null, older, null, null, null);

        handler.handle(staleStart);

        verify(projectionRepository, never()).save(any());
        assertThat(existing.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Should ignore non-lifecycle events such as waypoint reached or conformance breaches")
    void handle_nonLifecycleEvent_ignoresSafely() {
        FlightLifecycleContractEvent waypointEvent = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_WAYPOINT_REACHED,
                "flight-2", "FL-002", null, null, null, null,
                "drone-2", "hub-dep", "hub-arr", "hub-arr", "active",
                2, null, null, Instant.now(), null, null, null);

        handler.handle(waypointEvent);

        verify(projectionRepository, never()).save(any());
    }
}
