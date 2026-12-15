package com.utm.safety.emergency.kafka;

import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.infrastructure.kafka.FlightLifecycleConsumer;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.safety.emergency.application.DecisionEngineService;
import com.utm.safety.emergency.application.EmergencyIncidentServiceImpl;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: FlightLifecycleConsumer (Auto-resolve & Timer Cancellation)")
class FlightLifecycleConsumerTest {

    @Mock
    private EmergencyIncidentRepository incidentRepository;

    @Mock
    private EmergencyIncidentMapper incidentMapper;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private DecisionEngineService decisionEngine;

    @Mock
    private AlertCommandPort alertClient;

    private FlightLifecycleConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = EmergencyTestAssembler.assembleFlightLifecycleConsumer(
                incidentRepository, incidentMapper, messagingTemplate, decisionEngine, alertClient, null, null);
    }

    @Test
    @DisplayName("onFlightEventReceived cancels pending confirmation timer, resolves open incident, and clears linked alerts")
    void onFlightEventReceived_whenFlightCompleted_cancelsTimerAndResolvesIncidentAndAlerts() {
        EmergencyIncident incident = EmergencyIncident.builder()
                .id("inc-pending-1")
                .droneId("drone-1")
                .flightId("flight-1")
                .emergencyType(EmergencyType.BATTERY_LOW)
                .severity(EmergencySeverity.WARNING)
                .status(IncidentStatus.PENDING_CONFIRMATION)
                .detectedAt(ZonedDateTime.now())
                .build();

        EmergencyIncidentVm vm = mock(EmergencyIncidentVm.class);
        when(vm.droneId()).thenReturn("drone-1");
        when(vm.flightId()).thenReturn("flight-1");

        when(incidentRepository.findByFlightIdAndStatusIn("flight-1", EmergencyIncidentServiceImpl.OPEN_STATUSES))
                .thenReturn(List.of(incident));
        when(incidentRepository.saveAll(List.of(incident))).thenReturn(List.of(incident));
        when(incidentMapper.toVm(incident)).thenReturn(vm);

        FlightLifecycleEvent event = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_COMPLETED,
                "flight-1", "FL-001", null, null, null, null,
                "drone-1", "hub-1", "hub-2", "hub-2", "completed",
                null, 0.5, null, ZonedDateTime.now());

        consumer.onFlightEventReceived("flight-1", event);

        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(incident.getResolvedBy()).isEqualTo("system");
        assertThat(incident.getResolutionNotes()).contains("FLIGHT_COMPLETED");
        verify(decisionEngine).cancelPendingConfirmation("inc-pending-1");
        verify(alertClient).resolveByIncidentId(eq("inc-pending-1"), anyString());
        verify(messagingTemplate).convertAndSend("/topic/emergency/incidents", vm);
    }

    @Test
    @DisplayName("onFlightEventReceived does NOT auto-resolve open emergency incidents on FLIGHT_DIVERTED or FLIGHT_EMERGENCY_LANDING")
    void onFlightEventReceived_whenFlightDivertedOrEmergencyLanding_keepsIncidentsOpen() {
        FlightLifecycleEvent divertedEvent = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_DIVERTED,
                "flight-1", "FL-001", null, null, null, null,
                "drone-1", "hub-1", "hub-2", null, "diverted",
                null, null, "Low battery diversion", ZonedDateTime.now());
        FlightLifecycleEvent emergencyLandingEvent = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING,
                "flight-1", "FL-001", null, null, null, null,
                "drone-1", "hub-1", "hub-2", null, "emergency_landing",
                null, null, "Motor anomaly", ZonedDateTime.now());

        consumer.onFlightEventReceived("flight-1", divertedEvent);
        consumer.onFlightEventReceived("flight-1", emergencyLandingEvent);

        verify(incidentRepository, never()).findByFlightIdAndStatusIn(anyString(), org.mockito.ArgumentMatchers.anyList());
        verify(incidentRepository, never()).saveAll(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("onFlightEventReceived publishes INCIDENT_RESOLVED state event when optional publisher is present")
    void onFlightEventReceived_whenFlightCompletedWithPublisher_publishesIncidentResolvedEvent() {
        com.utm.safety.emergency.infrastructure.kafka.EmergencyEventPublisher publisher = mock(com.utm.safety.emergency.infrastructure.kafka.EmergencyEventPublisher.class);
        FlightLifecycleConsumer publishingConsumer = EmergencyTestAssembler.assembleFlightLifecycleConsumer(
                incidentRepository, incidentMapper, messagingTemplate, decisionEngine, alertClient, publisher, null);

        EmergencyIncident incident = EmergencyIncident.builder()
                .id("inc-pub-1")
                .droneId("drone-1")
                .flightId("flight-1")
                .emergencyType(EmergencyType.BATTERY_LOW)
                .severity(EmergencySeverity.WARNING)
                .status(IncidentStatus.ACTIVE)
                .detectedAt(ZonedDateTime.now())
                .build();
        EmergencyIncidentVm vm = mock(EmergencyIncidentVm.class);
        when(vm.droneId()).thenReturn("drone-1");
        when(vm.flightId()).thenReturn("flight-1");

        when(incidentRepository.findByFlightIdAndStatusIn("flight-1", EmergencyIncidentServiceImpl.OPEN_STATUSES))
                .thenReturn(List.of(incident));
        when(incidentRepository.saveAll(List.of(incident))).thenReturn(List.of(incident));
        when(incidentMapper.toVm(incident)).thenReturn(vm);

        FlightLifecycleEvent completedEvent = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_COMPLETED,
                "flight-1", "FL-001", null, null, null, null,
                "drone-1", "hub-1", "hub-2", "hub-2", "completed",
                null, 0.2, null, ZonedDateTime.now());

        publishingConsumer.onFlightEventReceived("flight-1", completedEvent);

        verify(publisher).publishStateEvent(EmergencyStateEvent.INCIDENT_RESOLVED, incident);
    }
}
