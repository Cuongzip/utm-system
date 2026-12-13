package com.utm.contracts.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: Contract Event Wire Serialization")
class ContractEventsSerializationTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    @DisplayName("Should serialize FlightLifecycleContractEvent with route summary and timestamp alias")
    void flightLifecycleContractEvent_roundTripsWithWaypointsAndTimestampAlias() {
        Instant now = Instant.parse("2026-12-13T12:00:00Z");
        FlightLifecycleContractEvent event = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_STARTED,
                "flight-1",
                "FL-001",
                "mission-1",
                "exec-1",
                0,
                1,
                "drone-1",
                "hub-dep",
                "hub-arr",
                "hub-arr",
                "ACTIVE",
                null,
                null,
                null,
                now,
                null,
                null,
                null,
                120.0,
                List.of(List.of(106.70, 10.77), List.of(106.71, 10.78)),
                List.of(new FlightLifecycleContractEvent.WaypointSummary(1, "WP1", 10.77, 106.70, 120.0))
        );

        String json = jsonMapper.writeValueAsString(event);
        @SuppressWarnings("unchecked")
        Map<String, Object> raw = jsonMapper.readValue(json, Map.class);
        assertThat(raw.get("timestamp")).isNotNull();
        assertThat(raw.get("occurredAt")).isNotNull();

        FlightLifecycleContractEvent decoded = jsonMapper.readValue(json, FlightLifecycleContractEvent.class);
        assertThat(decoded.flightId()).isEqualTo("flight-1");
        assertThat(decoded.cruisingAltitudeM()).isEqualTo(120.0);
        assertThat(decoded.plannedRouteCoordinates()).hasSize(2);
        assertThat(decoded.waypoints()).hasSize(1);
        assertThat(decoded.waypoints().getFirst().name()).isEqualTo("WP1");
        assertThat(decoded.occurredAt()).isEqualTo(now);

        String legacyJson = "{\"eventType\":\"FLIGHT_STARTED\",\"flightId\":\"flight-legacy\",\"timestamp\":\"2026-12-13T12:00:00Z\"}";
        FlightLifecycleContractEvent legacyDecoded = jsonMapper.readValue(legacyJson, FlightLifecycleContractEvent.class);
        assertThat(legacyDecoded.flightId()).isEqualTo("flight-legacy");
        assertThat(legacyDecoded.occurredAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("Should serialize FlightConformanceBreachedEvent with factory helpers")
    void flightConformanceBreachedEvent_roundTripsConflictAndEmergencyBreaches() {
        Instant now = Instant.parse("2026-12-13T12:02:00Z");
        FlightConformanceBreachedEvent conflictEvent = FlightConformanceBreachedEvent.conflictBreach(
                "flight-1", "FL-001", "drone-1", "hub-1",
                "ROUTE_DEVIATION", "ROUTE_DEVIATION", "HIGH",
                "Off track by 65m", 10.77, 106.70, 85.0, 65.0, 4.0, Map.of("source", "conformance"), now);
        String json = jsonMapper.writeValueAsString(conflictEvent);

        FlightConformanceBreachedEvent decoded = jsonMapper.readValue(json, FlightConformanceBreachedEvent.class);
        assertThat(decoded.eventType()).isEqualTo(FlightConformanceBreachedEvent.CONFORMANCE_CONFLICT_BREACHED);
        assertThat(decoded.conflictType()).isEqualTo("ROUTE_DEVIATION");
        assertThat(decoded.severity()).isEqualTo("HIGH");
        assertThat(decoded.crossTrackErrorM()).isEqualTo(65.0);
        assertThat(decoded.occurredAt()).isEqualTo(now);

        FlightConformanceBreachedEvent emergencyEvent = FlightConformanceBreachedEvent.emergencyBreach(
                "flight-1", "FL-001", "drone-1", "hub-1",
                "LOST_LINK", "CRITICAL", "Severe telemetry timeout", 10.77, 106.70, 85.0, Map.of("ageSec", 30), now);
        assertThat(emergencyEvent.eventType()).isEqualTo(FlightConformanceBreachedEvent.CONFORMANCE_EMERGENCY_BREACHED);
        assertThat(emergencyEvent.emergencyType()).isEqualTo("LOST_LINK");
    }

    @Test
    @DisplayName("Should serialize DeviceLinkContractEvent with device identifier and registration status")
    void deviceLinkContractEvent_roundTripsFullPayload() {
        Instant seen = Instant.parse("2026-12-13T12:05:00Z");
        DeviceLinkContractEvent event = new DeviceLinkContractEvent(
                DeviceLinkContractEvent.DEVICE_BOUND,
                "dev-1",
                "drone-1",
                "DEV-SN-01",
                "MAVLINK",
                "ONLINE",
                "ACTIVE",
                seen,
                seen
        );

        String json = jsonMapper.writeValueAsString(event);
        DeviceLinkContractEvent decoded = jsonMapper.readValue(json, DeviceLinkContractEvent.class);
        assertThat(decoded.deviceId()).isEqualTo("dev-1");
        assertThat(decoded.deviceIdentifier()).isEqualTo("DEV-SN-01");
        assertThat(decoded.registrationStatus()).isEqualTo("ACTIVE");
        assertThat(decoded.connectionStatus()).isEqualTo("ONLINE");
        assertThat(decoded.lastSeenAt()).isEqualTo(seen);
    }
}
