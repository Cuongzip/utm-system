package com.utm.emergency.kafka;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.emergency.model.enumeration.EmergencySeverity;
import com.utm.emergency.model.enumeration.EmergencyType;
import com.utm.emergency.service.EmergencyIncidentService;
import com.utm.emergency.viewmodel.incident.EmergencyIncidentPostVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: EmergencyFlightConformanceHandler")
class EmergencyFlightConformanceHandlerTest {

    @Mock
    private EmergencyIncidentService emergencyIncidentService;

    @InjectMocks
    private EmergencyFlightConformanceHandler handler;

    @Test
    @DisplayName("Should create emergency incident on CONFORMANCE_EMERGENCY_BREACHED event")
    void handle_emergencyBreach_createsIncident() {
        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.emergencyBreach(
                "flight-1", "FL-001", "drone-1", "hub-1",
                "geofence_breach", "critical", "Severe corridor deviation",
                10.77, 106.70, 90.0, Map.of("crossTrackDistanceM", 75.0), Instant.now());

        handler.handle(event);

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService).createIncident(captor.capture(), eq("flight-conformance"));
        EmergencyIncidentPostVm postVm = captor.getValue();
        assertThat(postVm.flightId()).isEqualTo("flight-1");
        assertThat(postVm.droneId()).isEqualTo("drone-1");
        assertThat(postVm.emergencyType()).isEqualTo(EmergencyType.GEOFENCE_BREACH);
        assertThat(postVm.severity()).isEqualTo(EmergencySeverity.CRITICAL);
        assertThat(postVm.altitude()).isEqualTo(90.0);
    }

    @Test
    @DisplayName("Should handle duplicate incident idempotently without throwing")
    void handle_duplicateIncident_ignoresDuplicatedException() {
        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.emergencyBreach(
                "flight-2", "FL-002", "drone-2", "hub-1",
                "signal_lost", "critical", "Telemetry timeout",
                10.77, 106.70, 80.0, Map.of(), Instant.now());
        doThrow(new DuplicatedException("DUPLICATE_INCIDENT")).when(emergencyIncidentService)
                .createIncident(any(), eq("flight-conformance"));

        assertThatCode(() -> handler.handle(event)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should ignore non-emergency conformance events")
    void handle_conflictOnlyEvent_ignoresSafely() {
        FlightConformanceBreachedEvent conflictEvent = FlightConformanceBreachedEvent.conflictBreach(
                "flight-3", "FL-003", "drone-3", "hub-1",
                "geofence_violation", "LATERAL_CORRIDOR_BREACH", "high",
                "Deviated", 10.77, 106.70, 80.0, 25.0, 2.0, Map.of(), Instant.now());

        handler.handle(conflictEvent);

        verify(emergencyIncidentService, never()).createIncident(any(), any());
    }
}
