package com.utm.safety.emergency.kafka;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.safety.emergency.application.DecisionEngineService;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.infrastructure.kafka.EmergencyFlightConformanceHandler;
import com.utm.safety.emergency.application.EmergencyIncidentService;
import com.utm.safety.emergency.application.EmergencyIncidentServiceImpl;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

    @Test
    @DisplayName("Should not annotate handle with @Transactional so TransactionTemplate rollback on DuplicatedException does not poison an outer transaction")
    void handle_duplicateWithRealTransactionTemplate_rollsBackInnerTxCleanlyWithoutUnexpectedRollback() throws Exception {
        Method handleMethod = EmergencyFlightConformanceHandler.class.getMethod("handle", FlightConformanceBreachedEvent.class);
        assertThat(EmergencyFlightConformanceHandler.class.isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(handleMethod.isAnnotationPresent(Transactional.class)).isFalse();

        AtomicInteger rollbacks = new AtomicInteger();
        AtomicInteger commits = new AtomicInteger();
        AbstractPlatformTransactionManager txManager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                commits.incrementAndGet();
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
                rollbacks.incrementAndGet();
            }
        };

        EmergencyIncidentRepository incidentRepo = mock(EmergencyIncidentRepository.class);
        EmergencyIncidentMapper incidentMapper = mock(EmergencyIncidentMapper.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        DecisionEngineService decisionEngine = mock(DecisionEngineService.class);
        AlertCommandPort alertClient = mock(AlertCommandPort.class);

        EmergencyIncident existing = EmergencyIncident.builder()
                .id("inc-existing-1")
                .droneId("drone-2")
                .emergencyType(EmergencyType.SIGNAL_LOST)
                .severity(EmergencySeverity.CRITICAL)
                .status(IncidentStatus.ACTIVE)
                .build();
        when(incidentRepo.findFirstByDroneIdAndEmergencyTypeAndStatusInOrderByDetectedAtDesc(
                eq("drone-2"), eq(EmergencyType.SIGNAL_LOST), any()))
                .thenReturn(Optional.of(existing));

        EmergencyIncidentServiceImpl realService = EmergencyTestAssembler.assembleIncidentService(
                incidentRepo, incidentMapper, messagingTemplate, decisionEngine, alertClient,
                null, new TransactionTemplate(txManager));
        EmergencyFlightConformanceHandler realHandler = new EmergencyFlightConformanceHandler(realService);

        FlightConformanceBreachedEvent event = FlightConformanceBreachedEvent.emergencyBreach(
                "flight-2", "FL-002", "drone-2", "hub-1",
                "signal_lost", "critical", "Telemetry timeout",
                10.77, 106.70, 80.0, Map.of(), Instant.now());

        assertThatCode(() -> realHandler.handle(event)).doesNotThrowAnyException();
        assertThat(rollbacks.get()).isEqualTo(1);
        assertThat(commits.get()).isZero();
        verify(decisionEngine, never()).processEmergency(any());
    }
}
