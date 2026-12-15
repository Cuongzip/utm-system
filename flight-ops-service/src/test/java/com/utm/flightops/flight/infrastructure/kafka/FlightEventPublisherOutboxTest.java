package com.utm.flightops.flight.infrastructure.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightWaypoint;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: FlightEventPublisher Transactional Outbox")
class FlightEventPublisherOutboxTest {

    @Mock
    private OutboxPublisher outboxPublisher;

    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    @Test
    @DisplayName("Should persist enriched FlightLifecycleContractEvent with route and waypoints to outbox")
    void publish_activeFlight_persistsEnrichedLifecycleOutboxEvent() throws Exception {
        FlightEventPublisher publisher = FlightEventPublisher.createForTest(outboxPublisher, objectMapper);
        Flight flight = Flight.builder()
                .id("flight-1")
                .flightNumber("FL-001")
                .droneId("drone-1")
                .departureHubId("hub-dep")
                .arrivalHubId("hub-arr")
                .cruisingAltitudeM(110.0)
                .status(FlightStatus.ACTIVE)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.70, 10.77, 0.0),
                        List.of(106.71, 10.78, 110.0))))
                .waypoints(List.of(new FlightWaypoint(1, "WP1", 10.775, 106.705, 110.0, null, null)))
                .build();

        publisher.publish(FlightLifecycleContractEvent.FLIGHT_STARTED, flight, null, null, null);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxPublisher).publish(captor.capture());

        OutboxEvent saved = captor.getValue();
        assertThat(saved.aggregateType()).isEqualTo("Flight");
        assertThat(saved.aggregateId()).isEqualTo("flight-1");
        assertThat(saved.eventType()).isEqualTo(FlightLifecycleContractEvent.FLIGHT_STARTED);
        assertThat(saved.topic()).isEqualTo("utm.flight.events");

        FlightLifecycleContractEvent decoded = objectMapper.readValue(saved.payload(), FlightLifecycleContractEvent.class);
        assertThat(decoded.cruisingAltitudeM()).isEqualTo(110.0);
        assertThat(decoded.plannedRouteCoordinates()).hasSize(2);
        assertThat(decoded.waypoints()).hasSize(1);
        assertThat(decoded.waypoints().getFirst().name()).isEqualTo("WP1");
    }

    @Test
    @DisplayName("Should persist conformance conflict, emergency, and recovery events via outbox")
    void publishConformanceEvents_persistsConflictEmergencyAndRecoveredOutboxEvents() throws Exception {
        FlightEventPublisher publisher = FlightEventPublisher.createForTest(outboxPublisher, objectMapper);
        Flight flight = Flight.builder()
                .id("flight-2")
                .flightNumber("FL-002")
                .droneId("drone-2")
                .departureHubId("hub-dep")
                .build();
        FlightConformance conformance = FlightConformance.builder()
                .flight(flight)
                .status(ConformanceStatus.CONTINGENT)
                .crossTrackErrorM(42.5)
                .verticalErrorM(18.0)
                .build();
        TelemetryBriefVm telemetry = new TelemetryBriefVm(
                10.78, 106.71, 95.0, 12.0, 90.0, 70.0, ZonedDateTime.now());

        publisher.publishConformanceConflictBreach(
                flight, conformance, telemetry, "Off corridor", "geofence_violation", "LATERAL_CORRIDOR_BREACH");
        publisher.publishConformanceEmergencyBreach(
                flight, "geofence_breach", "critical", "Severe breach", telemetry, Map.of("crossTrack", 42.5));
        publisher.publishConformanceResolved(flight, "Back on corridor");

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxPublisher, org.mockito.Mockito.times(3)).publish(captor.capture());

        List<OutboxEvent> events = captor.getAllValues();
        FlightConformanceBreachedEvent conflict = objectMapper.readValue(
                events.get(0).payload(), FlightConformanceBreachedEvent.class);
        assertThat(conflict.eventType()).isEqualTo(FlightConformanceBreachedEvent.CONFORMANCE_CONFLICT_BREACHED);
        assertThat(conflict.severity()).isEqualTo("critical");
        assertThat(conflict.alertType()).isEqualTo("LATERAL_CORRIDOR_BREACH");

        FlightConformanceBreachedEvent emergency = objectMapper.readValue(
                events.get(1).payload(), FlightConformanceBreachedEvent.class);
        assertThat(emergency.eventType()).isEqualTo(FlightConformanceBreachedEvent.CONFORMANCE_EMERGENCY_BREACHED);
        assertThat(emergency.emergencyType()).isEqualTo("geofence_breach");

        FlightConformanceBreachedEvent recovered = objectMapper.readValue(
                events.get(2).payload(), FlightConformanceBreachedEvent.class);
        assertThat(recovered.eventType()).isEqualTo(FlightConformanceBreachedEvent.CONFORMANCE_RECOVERED);
        assertThat(recovered.message()).isEqualTo("Back on corridor");
    }
}
