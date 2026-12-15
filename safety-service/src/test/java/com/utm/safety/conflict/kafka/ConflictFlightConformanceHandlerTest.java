package com.utm.safety.conflict.kafka;

import com.utm.safety.conflict.api.viewmodel.conflict.ConflictPostVm;
import com.utm.safety.conflict.application.ConflictService;
import com.utm.safety.conflict.infrastructure.kafka.ConflictFlightConformanceHandler;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: ConflictFlightConformanceHandler")
class ConflictFlightConformanceHandlerTest {

    @Mock
    private ConflictService conflictService;

    @InjectMocks
    private ConflictFlightConformanceHandler handler;

    @Test
    @DisplayName("Should create or update conflict idempotently on CONFORMANCE_CONFLICT_BREACHED event")
    void handle_conformanceConflictBreach_delegatesToConflictService() {
        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.conflictBreach(
                "flight-1", "FL-001", "drone-1", "hub-1",
                "geofence_violation", "LATERAL_CORRIDOR_BREACH", "critical",
                "Deviated 45m", 10.77, 106.70, 95.0, 45.0, 5.0, Map.of("source", "conformance"), Instant.now());

        handler.handle(event);

        ArgumentCaptor<ConflictPostVm> captor = ArgumentCaptor.forClass(ConflictPostVm.class);
        verify(conflictService).createConflict(captor.capture(), eq("flight-conformance"));
        ConflictPostVm postVm = captor.getValue();
        assertThat(postVm.primaryFlightId()).isEqualTo("flight-1");
        assertThat(postVm.conflictType()).isEqualTo("geofence_violation");
        assertThat(postVm.severity()).isEqualTo("critical");
        assertThat(postVm.separationDistance()).isEqualTo(45.0);
        assertThat(postVm.data()).containsEntry("alertType", "LATERAL_CORRIDOR_BREACH");
    }

    @Test
    @DisplayName("Should resolve conformance conflicts on CONFORMANCE_RECOVERED and terminal flight lifecycle events")
    void handle_recoveredAndCompleted_resolvesConformanceConflicts() {
        FlightConformanceBreachedEvent recovered = FlightConformanceBreachedEvent.recovered(
                "flight-2", "FL-002", "drone-2", "Returned to corridor", Instant.now());
        handler.handle(recovered);
        verify(conflictService).resolveConformanceConflictsByFlight("flight-2", "Returned to corridor");

        FlightConformanceBreachedEvent completed = new FlightConformanceBreachedEvent(
                FlightLifecycleContractEvent.FLIGHT_COMPLETED, "flight-3", "FL-003", "drone-3",
                null, null, null, null, null, null, null, null, null, null, null, null, Instant.now());
        handler.handle(completed);
        verify(conflictService).resolveConformanceConflictsByFlight("flight-3", "Auto-resolved on flight event FLIGHT_COMPLETED");
    }

    @Test
    @DisplayName("Should ignore unrelated flight lifecycle or emergency breach events")
    void handle_unrelatedEvent_ignoresSafely() {
        FlightConformanceBreachedEvent emergencyOnly = FlightConformanceBreachedEvent.emergencyBreach(
                "flight-4", "FL-004", "drone-4", "hub-1", "signal_lost", "critical", "Link lost",
                10.77, 106.70, 80.0, Map.of(), Instant.now());

        handler.handle(emergencyOnly);

        verify(conflictService, never()).createConflict(any(), any());
        verify(conflictService, never()).resolveConformanceConflictsByFlight(any(), any());
    }
}
