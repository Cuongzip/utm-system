package com.utm.safety.emergency.service;

import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.application.DecisionEngineServiceImpl;
import com.utm.safety.emergency.application.ResponseExecutorService;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyConfigMapper;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyProtocolMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyConfig;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.domain.model.OperationalIntentState;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.model.VnAuthorityTier;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyConfigRepository;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyProtocolRepository;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.alert.api.AlertTriggerCommand;
import com.utm.safety.emergency.infrastructure.client.FlightClientService;
import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.safety.emergency.api.viewmodel.config.OperationModeVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.PendingConfirmationVm;
import com.utm.safety.emergency.api.viewmodel.protocol.EmergencyProtocolVm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: DecisionEngineServiceImpl (Specification-Driven)")
class DecisionEngineServiceTest {

    @Mock
    private EmergencyIncidentRepository incidentRepo;

    @Mock
    private EmergencyProtocolRepository protocolRepo;

    @Mock
    private EmergencyConfigRepository configRepo;

    @Mock
    private EmergencyConfigMapper configMapper;

    @Mock
    private EmergencyIncidentMapper incidentMapper;

    @Mock
    private EmergencyProtocolMapper protocolMapper;

    @Mock
    private AlertCommandPort alertClient;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private ResponseExecutorService responseExecutorService;

    private DecisionEngineServiceImpl decisionEngineService;

    @Captor
    private ArgumentCaptor<AlertTriggerCommand> alertPostCaptor;

    private EmergencyProtocol aircraftCollisionProtocol;
    private EmergencyProtocol batteryLowProtocol;

    private EmergencyProtocolVm createSampleProtocolVm(EmergencyProtocol p) {
        return new EmergencyProtocolVm(
                p.getId(),
                p.getName(),
                p.getDescription(),
                p.getEmergencyType(),
                p.getSeverity(),
                p.getResponseAction(),
                p.getFallbackAction(),
                p.isRequiresConfirmation(),
                p.getConfirmationTimeoutSeconds(),
                p.isAutoExecuteOnTimeout(),
                p.getPriority(),
                p.isActive(),
                p.isSystemDefault(),
                null,
                null);
    }

    private EmergencyIncidentVm createSampleIncidentVm(String id, String droneId, String flightId, EmergencyType type,
            EmergencySeverity severity, IncidentStatus status) {
        return new EmergencyIncidentVm(
                id,
                "INC-20261107-TEST",
                droneId,
                flightId,
                null,
                type,
                severity,
                status,
                "Emergency test message",
                null,
                null,
                null,
                null,
                ResponseAction.RTH,
                false,
                true,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                ZonedDateTime.now(ZoneOffset.UTC),
                ZonedDateTime.now(ZoneOffset.UTC),
                ZonedDateTime.now(ZoneOffset.UTC));
    }

    @BeforeEach
    void setUp() {
        decisionEngineService = EmergencyTestAssembler.assembleDecisionEngine(
                incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper, protocolMapper,
                alertClient, messagingTemplate, responseExecutorService, null, null, null);
        aircraftCollisionProtocol = EmergencyProtocol.builder()
                .id("10000000-0000-4000-8000-000000000001")
                .name("Aircraft Proximity")
                .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                .severity(EmergencySeverity.EMERGENCY)
                .responseAction(ResponseAction.DESCEND)
                .fallbackAction(ResponseAction.LAND)
                .requiresConfirmation(false)
                .confirmationTimeoutSeconds(0)
                .autoExecuteOnTimeout(true)
                .priority(1)
                .build();

        batteryLowProtocol = EmergencyProtocol.builder()
                .id("10000000-0000-4000-8000-000000000010")
                .name("Battery Low")
                .emergencyType(EmergencyType.BATTERY_LOW)
                .severity(EmergencySeverity.WARNING)
                .responseAction(ResponseAction.RTH)
                .fallbackAction(ResponseAction.LAND)
                .requiresConfirmation(true)
                .confirmationTimeoutSeconds(30)
                .autoExecuteOnTimeout(true)
                .priority(45)
                .build();

        when(protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true))
                .thenReturn(List.of(aircraftCollisionProtocol, batteryLowProtocol));
        decisionEngineService.reloadProtocols();
    }

    @AfterEach
    void tearDown() {
        decisionEngineService.destroy();
    }

    @Nested
    @DisplayName("prioritizeEmergencies Tests")
    class PrioritizeEmergenciesTests {

        @Test
        @DisplayName("prioritizeEmergencies sorts incidents according to aviation safety severity hierarchy")
        void prioritizeEmergencies_sortsByHierarchy() {
            EmergencyIncident i1 = EmergencyIncident.builder().id("1").emergencyType(EmergencyType.BATTERY_LOW).build();
            EmergencyIncident i2 = EmergencyIncident.builder().id("2").emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                    .build();
            EmergencyIncident i3 = EmergencyIncident.builder().id("3").emergencyType(EmergencyType.MOTOR_FAILURE)
                    .build();

            List<EmergencyIncident> sorted = decisionEngineService.prioritizeEmergencies(List.of(i1, i2, i3));

            assertThat(sorted).hasSize(3);
            assertThat(sorted.get(0).getEmergencyType()).isEqualTo(EmergencyType.COLLISION_AIRCRAFT);
            assertThat(sorted.get(1).getEmergencyType()).isEqualTo(EmergencyType.MOTOR_FAILURE);
            assertThat(sorted.get(2).getEmergencyType()).isEqualTo(EmergencyType.BATTERY_LOW);
        }

        @Test
        @DisplayName("prioritizeEmergencies with null input returns empty list")
        void prioritizeEmergencies_withNull_returnsEmptyList() {
            assertThat(decisionEngineService.prioritizeEmergencies(null)).isEmpty();
        }
    }

    @Nested
    @DisplayName("findMatchingProtocol Tests")
    class FindMatchingProtocolTests {

        @Test
        @DisplayName("findMatchingProtocol matches exact emergency type and severity")
        void findMatchingProtocol_exactMatch() {
            EmergencyProtocol result = decisionEngineService.findMatchingProtocol(EmergencyType.COLLISION_AIRCRAFT,
                    EmergencySeverity.EMERGENCY);

            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo("10000000-0000-4000-8000-000000000001");
            assertThat(result.getResponseAction()).isEqualTo(ResponseAction.DESCEND);
        }

        @Test
        @DisplayName("findMatchingProtocol falls back to type match when severity does not match")
        void findMatchingProtocol_fallbackToType() {
            EmergencyProtocol result = decisionEngineService.findMatchingProtocol(EmergencyType.BATTERY_LOW,
                    EmergencySeverity.CRITICAL);

            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo("10000000-0000-4000-8000-000000000010");
        }

        @Test
        @DisplayName("findMatchingProtocol returns null when no matching protocol exists")
        void findMatchingProtocol_whenNotFound_returnsNull() {
            EmergencyProtocol result = decisionEngineService.findMatchingProtocol(EmergencyType.GPS_DEGRADED,
                    EmergencySeverity.WARNING);

            assertThat(result).isNull();
        }
    }

    @Nested
    @DisplayName("processEmergency Tests")
    class ProcessEmergencyTests {

        @Test
        @DisplayName("processEmergency immediately auto-executes when protocol does not require confirmation")
        void processEmergency_immediateAutoExecute() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-auto-1")
                    .droneId("drone-100")
                    .flightId("flight-100")
                    .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                    .severity(EmergencySeverity.EMERGENCY)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .message("Direct collision course with intruder aircraft")
                    .build();

            decisionEngineService.processEmergency(incident);

            assertThat(incident.isWasAutoExecuted()).isTrue();
            assertThat(incident.getProtocolId()).isEqualTo("10000000-0000-4000-8000-000000000001");
            verify(alertClient).triggerAlert(alertPostCaptor.capture());
            assertThat(alertPostCaptor.getValue().message()).contains("AUTO FAILSAFE: DESCEND");
            assertThat(alertPostCaptor.getValue().incidentId()).isEqualTo("inc-auto-1");
            assertThat(alertPostCaptor.getValue().alertType()).isEqualTo("COLLISION_WARNING");
            verify(responseExecutorService).executeResponse(incident, ResponseAction.DESCEND, ResponseAction.LAND);
        }

        @Test
        @DisplayName("processEmergency queues incident for confirmation when in supervised mode and protocol requires it")
        void processEmergency_supervisedConfirmationQueue() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-supervised-1")
                    .droneId("drone-200")
                    .flightId("flight-200")
                    .emergencyType(EmergencyType.BATTERY_LOW)
                    .severity(EmergencySeverity.WARNING)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .message("Battery dropped below 20%")
                    .build();

            EmergencyIncidentVm incVm = createSampleIncidentVm("inc-supervised-1", "drone-200", "flight-200",
                    EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING, IncidentStatus.PENDING_CONFIRMATION);

            when(incidentMapper.toVm(incident)).thenReturn(incVm);
            when(protocolMapper.toVm(batteryLowProtocol)).thenReturn(createSampleProtocolVm(batteryLowProtocol));

            decisionEngineService.processEmergency(incident);

            assertThat(incident.getStatus()).isEqualTo(IncidentStatus.PENDING_CONFIRMATION);
            assertThat(incident.getProtocolId()).isEqualTo("10000000-0000-4000-8000-000000000010");
            assertThat(incident.isConfirmationRequired()).isTrue();
            assertThat(incident.getConfirmationTimeoutAt()).isNotNull();
            assertThat(incident.getResponseAction()).isEqualTo(ResponseAction.RTH);

            verify(incidentRepo).save(incident);
            verify(messagingTemplate).convertAndSend(eq("/topic/emergency/pending"), any(PendingConfirmationVm.class));
            verify(alertClient).triggerAlert(alertPostCaptor.capture());
            assertThat(alertPostCaptor.getValue().message()).contains("Action RTH awaits confirmation");
            assertThat(alertPostCaptor.getValue().incidentId()).isEqualTo("inc-supervised-1");

            List<PendingConfirmationVm> pending = decisionEngineService.getPendingConfirmations();
            assertThat(pending).hasSize(1);
            assertThat(pending.get(0).incidentId()).isEqualTo("inc-supervised-1");
        }

        @Test
        @DisplayName("processEmergency executes immediate LAND and publishes fallback alert when no protocol is configured")
        void processEmergency_whenNoProtocol_executesImmediateLand() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-unmatched")
                    .droneId("drone-weather-1")
                    .flightId("flight-weather-1")
                    .emergencyType(EmergencyType.WEATHER_VISIBILITY)
                    .severity(EmergencySeverity.WARNING)
                    .message("Visibility dropped below safe threshold")
                    .build();

            decisionEngineService.processEmergency(incident);

            verify(alertClient).triggerAlert(alertPostCaptor.capture());
            assertThat(alertPostCaptor.getValue().alertType()).isEqualTo("WEATHER_HAZARD");
            assertThat(alertPostCaptor.getValue().severity()).isEqualTo("MEDIUM");
            verify(responseExecutorService).executeResponse(incident, ResponseAction.LAND, null);
        }

        @Test
        @DisplayName("processEmergency records delegated ACAS maneuver audit without duplicate alert or C2 dispatch")
        void processEmergency_whenDelegatedFromConflict_recordsAuditOnly() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-delegated-1")
                    .droneId("drone-101")
                    .flightId("flight-101")
                    .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                    .severity(EmergencySeverity.CRITICAL)
                    .detectionData(java.util.Map.of(
                            "delegatedFromConflict", true,
                            "conflictId", "conflict-acas-1",
                            "executedAction", "CLIMB"))
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .message("CRITICAL mid-air separation loss with flight FL-002")
                    .build();

            decisionEngineService.processEmergency(incident);

            assertThat(incident.isWasAutoExecuted()).isTrue();
            assertThat(incident.isConfirmationRequired()).isFalse();
            assertThat(incident.getProtocolId()).isEqualTo("10000000-0000-4000-8000-000000000001");
            verify(responseExecutorService).recordDelegatedConflictAudit(incident, ResponseAction.CLIMB);
            verify(responseExecutorService, never()).executeResponse(any(), any(), any());
            verify(alertClient, never()).triggerAlert(any());
        }
    }

    @Nested
    @DisplayName("confirmAction Tests")
    class ConfirmActionTests {

        @Test
        @DisplayName("confirmAction when approved executes failsafe response and broadcasts confirmed event")
        void confirmAction_whenApproved_executesResponse() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-confirm-1")
                    .droneId("drone-200")
                    .flightId("flight-200")
                    .emergencyType(EmergencyType.BATTERY_LOW)
                    .severity(EmergencySeverity.WARNING)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .message("Battery low")
                    .build();

            when(incidentMapper.toVm(incident)).thenReturn(createSampleIncidentVm("inc-confirm-1", "drone-200",
                    "flight-200", EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING, IncidentStatus.EXECUTING));
            when(protocolMapper.toVm(batteryLowProtocol)).thenReturn(createSampleProtocolVm(batteryLowProtocol));

            decisionEngineService.processEmergency(incident);

            EmergencyIncidentVm result = decisionEngineService.confirmAction("inc-confirm-1", true, "atc_sarah");

            assertThat(result).isNotNull();
            assertThat(incident.getConfirmedBy()).isEqualTo("atc_sarah");
            assertThat(incident.getConfirmedAt()).isNotNull();

            verify(responseExecutorService).executeResponse(incident, ResponseAction.RTH, ResponseAction.LAND);
            verify(messagingTemplate).convertAndSend(eq("/topic/emergency/confirmed"), any(Object.class));
            assertThat(decisionEngineService.getPendingConfirmations()).isEmpty();
        }

        @Test
        @DisplayName("confirmAction when rejected marks incident as REJECTED with notes and resolves linked alerts")
        void confirmAction_whenRejected_marksRejected() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-confirm-2")
                    .droneId("drone-200")
                    .flightId("flight-200")
                    .emergencyType(EmergencyType.BATTERY_LOW)
                    .severity(EmergencySeverity.WARNING)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .message("Battery low")
                    .build();

            when(incidentMapper.toVm(incident)).thenReturn(createSampleIncidentVm("inc-confirm-2", "drone-200",
                    "flight-200", EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING, IncidentStatus.REJECTED));
            when(protocolMapper.toVm(batteryLowProtocol)).thenReturn(createSampleProtocolVm(batteryLowProtocol));

            decisionEngineService.processEmergency(incident);

            EmergencyIncidentVm result = decisionEngineService.confirmAction("inc-confirm-2", false, "pilot_mike");

            assertThat(result).isNotNull();
            assertThat(incident.getStatus()).isEqualTo(IncidentStatus.REJECTED);
            assertThat(incident.getResolutionNotes()).isEqualTo("Action rejected by operator");
            assertThat(incident.getResolvedBy()).isEqualTo("pilot_mike");

            verify(incidentRepo, times(2)).save(incident);
            verify(alertClient).resolveByIncidentId(eq("inc-confirm-2"), contains("rejected"));
            verify(responseExecutorService, never()).executeResponse(any(), any(), any());
            assertThat(decisionEngineService.getPendingConfirmations()).isEmpty();
        }

        @Test
        @DisplayName("confirmAction when rejected does not emit INCIDENT_CREATED Kafka state event")
        void confirmAction_whenRejected_doesNotPublishIncidentCreatedStateEvent() {
            com.utm.safety.emergency.infrastructure.kafka.EmergencyEventPublisher publisher = org.mockito.Mockito.mock(
                    com.utm.safety.emergency.infrastructure.kafka.EmergencyEventPublisher.class);
            DecisionEngineServiceImpl engineWithPublisher = EmergencyTestAssembler.assembleDecisionEngine(
                    incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper, protocolMapper,
                    alertClient, messagingTemplate, responseExecutorService, null, publisher, null);
            try {
                engineWithPublisher.reloadProtocols();
                EmergencyIncident incident = EmergencyIncident.builder()
                        .id("inc-reject-event")
                        .droneId("drone-209")
                        .flightId("flight-209")
                        .emergencyType(EmergencyType.BATTERY_LOW)
                        .severity(EmergencySeverity.WARNING)
                        .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                        .message("Battery low")
                        .build();

                when(incidentMapper.toVm(incident)).thenReturn(createSampleIncidentVm("inc-reject-event", "drone-209",
                        "flight-209", EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING, IncidentStatus.REJECTED));
                when(protocolMapper.toVm(batteryLowProtocol)).thenReturn(createSampleProtocolVm(batteryLowProtocol));

                engineWithPublisher.processEmergency(incident);
                org.mockito.Mockito.clearInvocations(publisher);

                engineWithPublisher.confirmAction("inc-reject-event", false, "pilot_mike");

                assertThat(incident.getStatus()).isEqualTo(IncidentStatus.REJECTED);
                verify(publisher, never()).publishStateEvent(
                        eq(com.utm.commonlibrary.kafka.event.EmergencyStateEvent.INCIDENT_CREATED), any());
            } finally {
                engineWithPublisher.destroy();
            }
        }

        @Test
        @DisplayName("confirmAction recovers pending confirmation from DB when in-memory queue was cleared after restart")
        void confirmAction_whenPendingInDbAfterRestart_executesResponse() {
            EmergencyIncident dbIncident = EmergencyIncident.builder()
                    .id("inc-restart-1")
                    .droneId("drone-201")
                    .flightId("flight-201")
                    .emergencyType(EmergencyType.BATTERY_LOW)
                    .severity(EmergencySeverity.WARNING)
                    .status(IncidentStatus.PENDING_CONFIRMATION)
                    .responseAction(ResponseAction.RTH)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(incidentRepo.findById("inc-restart-1")).thenReturn(Optional.of(dbIncident));
            when(incidentMapper.toVm(dbIncident)).thenReturn(createSampleIncidentVm("inc-restart-1", "drone-201",
                    "flight-201", EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING, IncidentStatus.EXECUTING));

            EmergencyIncidentVm result = decisionEngineService.confirmAction("inc-restart-1", true, "atc_ops");

            assertThat(result).isNotNull();
            assertThat(dbIncident.getConfirmedBy()).isEqualTo("atc_ops");
            verify(responseExecutorService).executeResponse(dbIncident, ResponseAction.RTH, ResponseAction.LAND);
        }

        @Test
        @DisplayName("confirmAction throws NotFoundException when incident is not in pending confirmation queue")
        void confirmAction_whenNotPending_throwsNotFoundException() {
            assertThatThrownBy(() -> decisionEngineService.confirmAction("non-existent-inc", true, "atc"))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessage("Pending confirmation for incident is not found")
                    .extracting(ex -> ((NotFoundException) ex).getParams().get("id"))
                    .isEqualTo("non-existent-inc");
        }
    }

    @Nested
    @DisplayName("setMode and operation mode Tests")
    class SetModeTests {

        @Test
        @DisplayName("setMode saves config to repository and broadcasts mode update via WebSocket")
        void setMode_savesConfigAndBroadcasts() {
            when(configRepo.findByKey("operation_mode")).thenReturn(Optional.empty());
            EmergencyConfig config = new EmergencyConfig();
            when(configMapper.toEntity(eq("operation_mode"), eq("\"auto\""), any(String.class))).thenReturn(config);

            decisionEngineService.setMode(OperationMode.AUTO);

            assertThat(decisionEngineService.getMode()).isEqualTo(OperationMode.AUTO);
            verify(configRepo).save(config);
            verify(messagingTemplate).convertAndSend(eq("/topic/emergency/mode"),
                    eq(new OperationModeVm(OperationMode.AUTO)));
        }
    }

    @Nested
    @DisplayName("handleTimeout Tests")
    class HandleTimeoutTests {

        @Test
        @DisplayName("handleTimeout auto-executes when protocol has autoExecuteOnTimeout=true")
        void handleTimeout_whenAutoExecuteTrue_executesResponse() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-timeout-1")
                    .droneId("drone-300")
                    .flightId("flight-300")
                    .emergencyType(EmergencyType.BATTERY_LOW)
                    .severity(EmergencySeverity.WARNING)
                    .status(IncidentStatus.PENDING_CONFIRMATION)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(incidentMapper.toVm(incident))
                    .thenReturn(createSampleIncidentVm("inc-timeout-1", "drone-300", "flight-300",
                            EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING, IncidentStatus.PENDING_CONFIRMATION));
            when(protocolMapper.toVm(batteryLowProtocol)).thenReturn(createSampleProtocolVm(batteryLowProtocol));
            when(incidentRepo.findById("inc-timeout-1")).thenReturn(Optional.of(incident));

            decisionEngineService.processEmergency(incident);

            decisionEngineService.handleTimeout("inc-timeout-1");

            assertThat(incident.isWasAutoExecuted()).isTrue();
            verify(responseExecutorService).executeResponse(incident, ResponseAction.RTH, ResponseAction.LAND);
        }
    }

    @Nested
    @DisplayName("Wave 5 Lost-C2 Lookup, SORA ESTOP Safety Gate, CONTINGENT SLA & VN Tiers")
    class Wave5ContingencyAndSafetyGateTests {

        @Test
        @DisplayName("SIGNAL_LOST honors flight pre-declared lostC2LinkProcedure and stamps CONTINGENT SLA & VN tiers")
        void processEmergency_signalLost_usesFlightLostC2AndStampsCompliantFields() {
            FlightClientService mockFlightClient = org.mockito.Mockito.mock(FlightClientService.class);
            DecisionEngineServiceImpl engine = EmergencyTestAssembler.assembleDecisionEngine(
                    incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper,
                    protocolMapper, alertClient, messagingTemplate, responseExecutorService,
                    null, null, mockFlightClient);
            engine.setMode(OperationMode.AUTO);

            EmergencyProtocol c2Protocol = EmergencyProtocol.builder()
                    .id("proto-c2")
                    .name("Signal Lost Hover")
                    .emergencyType(EmergencyType.SIGNAL_LOST)
                    .severity(EmergencySeverity.WARNING)
                    .responseAction(ResponseAction.HOVER)
                    .fallbackAction(ResponseAction.LAND)
                    .requiresConfirmation(false)
                    .confirmationTimeoutSeconds(0)
                    .autoExecuteOnTimeout(true)
                    .priority(10)
                    .build();
            when(protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true)).thenReturn(List.of(c2Protocol));
            engine.reloadProtocols();
            when(mockFlightClient.getFlightById("fl-c2-w5")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-c2-w5", "FL-C2", "dr-c2", "hub-1", "hub-2", "active",
                            "LAND_NOW", "URBAN_UNDER_5000", 130.0, "SAIL_III", "SPECIFIC", 130.0, "COMMERCIAL")));

            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-c2-w5")
                    .droneId("dr-c2")
                    .flightId("fl-c2-w5")
                    .emergencyType(EmergencyType.SIGNAL_LOST)
                    .severity(EmergencySeverity.WARNING)
                    .message("C2 link lost")
                    .altitude(130.0)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            engine.processEmergency(incident);

            assertThat(incident.getOperationalIntentState()).isEqualTo(OperationalIntentState.CONTINGENT);
            assertThat(incident.getContingentDeclaredAt()).isNotNull();
            assertThat(incident.getContingentNotifiedAt()).isNotNull();
            assertThat(java.time.Duration.between(incident.getContingentDeclaredAt(), incident.getContingentNotifiedAt()).toSeconds())
                    .isLessThanOrEqualTo(5L);
            assertThat(incident.getErpNotified()).isTrue();
            assertThat(incident.getLostC2ProcedureApplied()).isEqualTo("LAND_NOW");
            assertThat(incident.getVnAuthorityTier()).isEqualTo(VnAuthorityTier.CUC_TAC_CHIEN);
            verify(responseExecutorService).executeResponse(incident, ResponseAction.LAND, ResponseAction.LAND);
        }

        @Test
        @DisplayName("SORA GRB ESTOP safety gate forces confirmation in AUTO mode and downgrades timeout to LAND")
        void processEmergency_estopPopulated_forcesConfirmationAndDowngradesTimeoutToLand() {
            FlightClientService mockFlightClient = org.mockito.Mockito.mock(FlightClientService.class);
            DecisionEngineServiceImpl engine = EmergencyTestAssembler.assembleDecisionEngine(
                    incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper,
                    protocolMapper, alertClient, messagingTemplate, responseExecutorService,
                    null, null, mockFlightClient);
            engine.setMode(OperationMode.AUTO);

            EmergencyProtocol estopProtocol = EmergencyProtocol.builder()
                    .id("proto-estop")
                    .name("Emergency Stop")
                    .emergencyType(EmergencyType.MOTOR_FAILURE)
                    .severity(EmergencySeverity.EMERGENCY)
                    .responseAction(ResponseAction.ESTOP)
                    .fallbackAction(ResponseAction.LAND)
                    .requiresConfirmation(false)
                    .confirmationTimeoutSeconds(15)
                    .autoExecuteOnTimeout(true)
                    .priority(1)
                    .build();
            when(protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true)).thenReturn(List.of(estopProtocol));
            engine.reloadProtocols();
            when(mockFlightClient.getFlightById("fl-estop-w5")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-estop-w5", "FL-ESTOP", "dr-es", "hub-1", "hub-2", "active",
                            "LAND_NOW", "DENSE_URBAN_UNDER_50000", 120.0, "SAIL_V", "SPECIFIC", 120.0, "COMMERCIAL")));

            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-estop-w5")
                    .droneId("dr-es")
                    .flightId("fl-estop-w5")
                    .emergencyType(EmergencyType.MOTOR_FAILURE)
                    .severity(EmergencySeverity.EMERGENCY)
                    .message("Rotor failure over city")
                    .altitude(120.0)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(incidentMapper.toVm(incident)).thenReturn(
                    createSampleIncidentVm("inc-estop-w5", "dr-es", "fl-estop-w5",
                            EmergencyType.MOTOR_FAILURE, EmergencySeverity.EMERGENCY, IncidentStatus.PENDING_CONFIRMATION));
            when(protocolMapper.toVm(estopProtocol)).thenReturn(createSampleProtocolVm(estopProtocol));
            when(incidentRepo.findById("inc-estop-w5")).thenReturn(Optional.of(incident));

            engine.processEmergency(incident);

            assertThat(incident.getEstopSafetyGateTriggered()).isTrue();
            assertThat(incident.getStatus()).isEqualTo(IncidentStatus.PENDING_CONFIRMATION);
            assertThat(incident.isConfirmationRequired()).isTrue();

            engine.handleTimeout("inc-estop-w5");

            verify(responseExecutorService).executeResponse(incident, ResponseAction.LAND, null);
        }

        @Test
        @DisplayName("Arbitrates active DIVERT maneuver against lower-rank RTH while allowing higher-rank COLLISION_AIRCRAFT override")
        void processEmergency_droneArbitration_preventsRthPreemptingDivertAndAllowsCollisionOverride() {
            EmergencyProtocol sigProtocol = EmergencyProtocol.builder()
                    .id("proto-sig")
                    .name("Signal Lost RTH")
                    .emergencyType(EmergencyType.SIGNAL_LOST)
                    .severity(EmergencySeverity.WARNING)
                    .responseAction(ResponseAction.RTH)
                    .fallbackAction(ResponseAction.LAND)
                    .requiresConfirmation(false)
                    .priority(5)
                    .build();
            EmergencyProtocol colProtocol = EmergencyProtocol.builder()
                    .id("proto-col")
                    .name("Aircraft Collision Avoid")
                    .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                    .severity(EmergencySeverity.EMERGENCY)
                    .responseAction(ResponseAction.CLIMB)
                    .fallbackAction(ResponseAction.HOVER)
                    .requiresConfirmation(false)
                    .priority(1)
                    .build();
            when(protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true))
                    .thenReturn(List.of(sigProtocol, colProtocol));
            decisionEngineService.reloadProtocols();

            EmergencyIncident activeDivert = EmergencyIncident.builder()
                    .id("inc-divert-act")
                    .droneId("dr-arb")
                    .flightId("fl-arb")
                    .emergencyType(EmergencyType.BATTERY_CRITICAL)
                    .severity(EmergencySeverity.CRITICAL)
                    .status(IncidentStatus.EXECUTING)
                    .responseAction(ResponseAction.DIVERT)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();
            when(incidentRepo.findByDroneIdAndStatusInOrderByDetectedAtDesc(eq("dr-arb"), any()))
                    .thenReturn(List.of(activeDivert));

            EmergencyIncident sigLost = EmergencyIncident.builder()
                    .id("inc-sig-low")
                    .droneId("dr-arb")
                    .flightId("fl-arb")
                    .emergencyType(EmergencyType.SIGNAL_LOST)
                    .severity(EmergencySeverity.WARNING)
                    .message("Signal lost during DIVERT")
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            decisionEngineService.processEmergency(sigLost);

            verify(responseExecutorService, never()).executeResponse(eq(sigLost), any(), any());
            assertThat(sigLost.getStatus()).isEqualTo(IncidentStatus.ACTIVE);

            EmergencyIncident collision = EmergencyIncident.builder()
                    .id("inc-col-high")
                    .droneId("dr-arb")
                    .flightId("fl-arb")
                    .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                    .severity(EmergencySeverity.EMERGENCY)
                    .message("Traffic convergence during DIVERT")
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            decisionEngineService.processEmergency(collision);

            verify(responseExecutorService).executeResponse(collision, ResponseAction.CLIMB, ResponseAction.HOVER);
        }

        @Test
        @DisplayName("Maps all 5 Lost-C2 procedures and supports RID_EMERGENCY and CONFORMANCE_TIMEOUT types")
        void mapLostC2AndNewEmergencyTypes_behavePerSpec() {
            FlightClientService mockFlightClient = org.mockito.Mockito.mock(FlightClientService.class);
            DecisionEngineServiceImpl engine = EmergencyTestAssembler.assembleDecisionEngine(
                    incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper,
                    protocolMapper, alertClient, messagingTemplate, responseExecutorService,
                    null, null, mockFlightClient);
            engine.setMode(OperationMode.AUTO);

            EmergencyProtocol ridProto = EmergencyProtocol.builder()
                    .id("proto-rid")
                    .name("Remote ID Emergency")
                    .emergencyType(EmergencyType.RID_EMERGENCY)
                    .severity(EmergencySeverity.CRITICAL)
                    .responseAction(ResponseAction.LAND)
                    .requiresConfirmation(false)
                    .priority(1)
                    .build();
            EmergencyProtocol timeoutProto = EmergencyProtocol.builder()
                    .id("proto-cto")
                    .name("Conformance Timeout")
                    .emergencyType(EmergencyType.CONFORMANCE_TIMEOUT)
                    .severity(EmergencySeverity.CRITICAL)
                    .responseAction(ResponseAction.RTH)
                    .fallbackAction(ResponseAction.DIVERT)
                    .requiresConfirmation(false)
                    .priority(2)
                    .build();
            EmergencyProtocol sigProto = EmergencyProtocol.builder()
                    .id("proto-sig-c2")
                    .name("Lost C2")
                    .emergencyType(EmergencyType.SIGNAL_LOST)
                    .severity(EmergencySeverity.WARNING)
                    .responseAction(ResponseAction.RTH)
                    .requiresConfirmation(false)
                    .priority(3)
                    .build();
            when(protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true))
                    .thenReturn(List.of(ridProto, timeoutProto, sigProto));
            engine.reloadProtocols();

            when(mockFlightClient.getFlightById("fl-cont")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-cont", "FL-CONT", "dr-cont", "hub-1", "hub-2", "active",
                            "CONTINUE_MISSION", null, 80.0, null, null, 80.0, "COMMERCIAL")));
            EmergencyIncident sigContinue = EmergencyIncident.builder()
                    .id("inc-sig-cont")
                    .droneId("dr-cont")
                    .flightId("fl-cont")
                    .emergencyType(EmergencyType.SIGNAL_LOST)
                    .severity(EmergencySeverity.WARNING)
                    .message("C2 lost continue")
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();
            engine.processEmergency(sigContinue);
            verify(responseExecutorService).executeResponse(sigContinue, ResponseAction.NONE, null);

            when(mockFlightClient.getFlightById("fl-div-c2")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-div-c2", "FL-DIVC2", "dr-divc2", "hub-1", "hub-2", "active",
                            "DIVERT_TO_ALTERNATE", null, 80.0, null, null, 80.0, "COMMERCIAL")));
            EmergencyIncident sigDivert = EmergencyIncident.builder()
                    .id("inc-sig-div")
                    .droneId("dr-divc2")
                    .flightId("fl-div-c2")
                    .emergencyType(EmergencyType.SIGNAL_LOST)
                    .severity(EmergencySeverity.WARNING)
                    .message("C2 lost divert")
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();
            engine.processEmergency(sigDivert);
            verify(responseExecutorService).executeResponse(sigDivert, ResponseAction.DIVERT, null);

            EmergencyIncident ridIncident = EmergencyIncident.builder()
                    .id("inc-rid-1")
                    .droneId("dr-rid")
                    .emergencyType(EmergencyType.RID_EMERGENCY)
                    .severity(EmergencySeverity.CRITICAL)
                    .message("RID emergency broadcast")
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();
            engine.processEmergency(ridIncident);
            verify(responseExecutorService).executeResponse(ridIncident, ResponseAction.LAND, null);
        }

        @Test
        @DisplayName("LAND with ESTOP fallback does not trigger 30s SORA ESTOP gate and GEOFENCE_BREACH DIVERT supersedes active RTH")
        void estopGateRestrictionAndGeofenceDivertSupersession_behaveSafely() {
            FlightClientService mockFlightClient = org.mockito.Mockito.mock(FlightClientService.class);
            DecisionEngineServiceImpl engine = EmergencyTestAssembler.assembleDecisionEngine(
                    incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper,
                    protocolMapper, alertClient, messagingTemplate, responseExecutorService,
                    null, null, mockFlightClient);
            try {
                engine.setMode(OperationMode.AUTO);
                EmergencyProtocol landWithEstopFallback = EmergencyProtocol.builder()
                        .id("proto-land-estop")
                        .name("Land with ESTOP Fallback")
                        .emergencyType(EmergencyType.MOTOR_FAILURE)
                        .severity(EmergencySeverity.CRITICAL)
                        .responseAction(ResponseAction.LAND)
                        .fallbackAction(ResponseAction.ESTOP)
                        .requiresConfirmation(false)
                        .priority(1)
                        .build();
                EmergencyProtocol geofenceDivert = EmergencyProtocol.builder()
                        .id("proto-geo-div")
                        .name("Geofence Breach Divert")
                        .emergencyType(EmergencyType.GEOFENCE_BREACH)
                        .severity(EmergencySeverity.CRITICAL)
                        .responseAction(ResponseAction.DIVERT)
                        .fallbackAction(ResponseAction.LAND)
                        .requiresConfirmation(false)
                        .priority(2)
                        .build();
                when(protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true))
                        .thenReturn(List.of(landWithEstopFallback, geofenceDivert));
                engine.reloadProtocols();

                when(mockFlightClient.getFlightById("fl-land-safe")).thenReturn(Optional.of(
                        new FlightSummaryVm("fl-land-safe", "FL-LAND", "dr-land-safe", "hub-1", "hub-2", "active",
                                "LAND_NOW", "DENSE_URBAN_UNDER_50000", 80.0, "SAIL_IV", "SPECIFIC", 80.0, "COMMERCIAL")));
                EmergencyIncident motorInc = EmergencyIncident.builder()
                        .id("inc-land-now")
                        .droneId("dr-land-safe")
                        .flightId("fl-land-safe")
                        .emergencyType(EmergencyType.MOTOR_FAILURE)
                        .severity(EmergencySeverity.CRITICAL)
                        .message("Motor anomaly")
                        .altitude(80.0)
                        .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                        .build();

                engine.processEmergency(motorInc);

                assertThat(motorInc.getEstopSafetyGateTriggered()).isNotEqualTo(Boolean.TRUE);
                verify(responseExecutorService).executeResponse(motorInc, ResponseAction.LAND, ResponseAction.ESTOP);

                EmergencyIncident activeRth = EmergencyIncident.builder()
                        .id("inc-active-rth")
                        .droneId("dr-geo")
                        .flightId("fl-geo")
                        .emergencyType(EmergencyType.BATTERY_LOW)
                        .severity(EmergencySeverity.WARNING)
                        .status(IncidentStatus.EXECUTING)
                        .responseAction(ResponseAction.RTH)
                        .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                        .build();
                when(incidentRepo.findByDroneIdAndStatusInOrderByDetectedAtDesc(eq("dr-geo"), any()))
                        .thenReturn(List.of(activeRth));

                EmergencyIncident geoInc = EmergencyIncident.builder()
                        .id("inc-geo-div")
                        .droneId("dr-geo")
                        .flightId("fl-geo")
                        .emergencyType(EmergencyType.GEOFENCE_BREACH)
                        .severity(EmergencySeverity.CRITICAL)
                        .message("Breached restricted zone during RTH")
                        .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                        .build();

                engine.processEmergency(geoInc);

                verify(responseExecutorService).executeResponse(geoInc, ResponseAction.DIVERT, ResponseAction.LAND);
            } finally {
                engine.destroy();
            }
        }

        @Test
        @DisplayName("processEmergency suppresses duplicate RTH when flight is already DIVERTED while preserving collision overrides")
        void processEmergency_divertedFlightSuppressesDuplicateRthButAllowsCollisionOverride() {
            FlightClientService mockFlightClient = org.mockito.Mockito.mock(FlightClientService.class);
            DecisionEngineServiceImpl engine = EmergencyTestAssembler.assembleDecisionEngine(
                    incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper,
                    protocolMapper, alertClient, messagingTemplate, responseExecutorService,
                    null, null, mockFlightClient);
            try {
                engine.setMode(OperationMode.AUTO);
                EmergencyProtocol geofenceRth = EmergencyProtocol.builder()
                        .id("proto-geo-rth")
                        .name("Geofence Breach RTH")
                        .emergencyType(EmergencyType.GEOFENCE_BREACH)
                        .severity(EmergencySeverity.CRITICAL)
                        .responseAction(ResponseAction.RTH)
                        .fallbackAction(ResponseAction.LAND)
                        .requiresConfirmation(false)
                        .priority(2)
                        .build();
                EmergencyProtocol collisionRth = EmergencyProtocol.builder()
                        .id("proto-col-rth")
                        .name("Collision Avoidance RTH")
                        .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                        .severity(EmergencySeverity.CRITICAL)
                        .responseAction(ResponseAction.RTH)
                        .fallbackAction(ResponseAction.LAND)
                        .requiresConfirmation(false)
                        .priority(1)
                        .build();
                when(protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true))
                        .thenReturn(List.of(collisionRth, geofenceRth));
                engine.reloadProtocols();

                when(mockFlightClient.getFlightById("fl-diverted")).thenReturn(Optional.of(
                        new FlightSummaryVm("fl-diverted", "FLT-DIV-1", "dr-diverted", "hub-1", "hub-2", "diverted")));

                EmergencyIncident duplicateGeo = EmergencyIncident.builder()
                        .id("inc-dup-rth")
                        .droneId("dr-diverted")
                        .flightId("fl-diverted")
                        .emergencyType(EmergencyType.GEOFENCE_BREACH)
                        .severity(EmergencySeverity.CRITICAL)
                        .message("Transient geofence overshoot during RTH")
                        .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                        .build();

                engine.processEmergency(duplicateGeo);

                assertThat(duplicateGeo.getStatus()).isEqualTo(IncidentStatus.ACTIVE);
                assertThat(duplicateGeo.getResponseAction()).isEqualTo(ResponseAction.NONE);
                assertThat(duplicateGeo.isWasAutoExecuted()).isFalse();
                verify(responseExecutorService, never()).executeResponse(eq(duplicateGeo), any(), any());
                verify(alertClient).triggerAlert(alertPostCaptor.capture());
                assertThat(alertPostCaptor.getValue().alertType()).isEqualTo("GEOFENCE_BREACH");
                assertThat(alertPostCaptor.getValue().detailsJson()).containsEntry("messageKey", "ALERT_MANEUVER_RETAINED");

                EmergencyIncident collisionOverride = EmergencyIncident.builder()
                        .id("inc-col-override")
                        .droneId("dr-diverted")
                        .flightId("fl-diverted")
                        .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                        .severity(EmergencySeverity.CRITICAL)
                        .message("Manned aircraft intrusion during RTH")
                        .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                        .build();

                engine.processEmergency(collisionOverride);

                verify(responseExecutorService).executeResponse(collisionOverride, ResponseAction.RTH, ResponseAction.LAND);
            } finally {
                engine.destroy();
            }
        }
    }
}
