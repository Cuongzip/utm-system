package com.utm.safety.emergency.application;

import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.protocol.EmergencyProtocolVm;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.PendingActionStatus;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyProtocolMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyPendingAction;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyPendingActionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: PendingConfirmationUseCase Race Guards & Recovery")
class PendingConfirmationUseCaseTest {

    @Mock
    private EmergencyIncidentRepository incidentRepo;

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

    private EmergencyPendingActionRepository pendingRepo;
    private PendingActionTimerRegistry timerRegistry;
    private PendingConfirmationUseCase useCase;
    private EmergencyProtocol batteryProtocol;

    @BeforeEach
    void setUp() {
        pendingRepo = EmergencyTestAssembler.inMemoryPendingActionRepository();
        EmergencyProtocolMatcher matcher = new EmergencyProtocolMatcher();
        EmergencyTransactionSupport txSupport = new EmergencyTransactionSupport(EmergencyTestAssembler.providerOf(null));
        EmergencyAlertPayloadBuilder alertBuilder = new EmergencyAlertPayloadBuilder(matcher);
        EmergencyNotificationBroadcaster broadcaster = new EmergencyNotificationBroadcaster(
                incidentMapper, messagingTemplate, matcher, EmergencyTestAssembler.providerOf(null), txSupport);
        timerRegistry = new PendingActionTimerRegistry(pendingRepo, incidentRepo);
        useCase = new PendingConfirmationUseCase(
                pendingRepo, incidentRepo, incidentMapper, protocolMapper, alertClient,
                messagingTemplate, responseExecutorService, matcher, alertBuilder, broadcaster, txSupport, timerRegistry);

        batteryProtocol = EmergencyProtocol.builder()
                .id("proto-batt-1")
                .name("Battery Low")
                .emergencyType(EmergencyType.BATTERY_LOW)
                .severity(EmergencySeverity.WARNING)
                .responseAction(ResponseAction.RTH)
                .fallbackAction(ResponseAction.LAND)
                .requiresConfirmation(true)
                .confirmationTimeoutSeconds(30)
                .autoExecuteOnTimeout(true)
                .priority(10)
                .build();
    }

    @AfterEach
    void tearDown() {
        useCase.destroy();
    }

    @Test
    @DisplayName("Duplicate confirmAction transitions incident out of PENDING_CONFIRMATION atomically and rejects second confirm")
    void confirmAction_duplicateOrConcurrentConfirm_executesOnlyOnce() {
        EmergencyIncident incident = buildPendingIncident("inc-dup-1");
        when(incidentRepo.findByIdForUpdate("inc-dup-1")).thenReturn(Optional.of(incident));
        when(incidentRepo.save(any(EmergencyIncident.class))).thenAnswer(inv -> inv.getArgument(0));
        when(incidentMapper.toVm(incident)).thenReturn(mock(EmergencyIncidentVm.class));
        when(protocolMapper.toVm(batteryProtocol)).thenReturn(mock(EmergencyProtocolVm.class));

        useCase.queueForConfirmation(incident, batteryProtocol, ResponseAction.RTH);
        useCase.confirmAction("inc-dup-1", true, "atc_one", (t, s) -> batteryProtocol, i -> false);

        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.EXECUTING);
        assertThat(pendingRepo.findByIncidentId("inc-dup-1")).get()
                .extracting(EmergencyPendingAction::getStatus)
                .isEqualTo(PendingActionStatus.CONFIRMED);

        assertThatThrownBy(() -> useCase.confirmAction("inc-dup-1", true, "atc_two", (t, s) -> batteryProtocol, i -> false))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> useCase.confirmAction("inc-dup-1", false, "atc_two", (t, s) -> batteryProtocol, i -> false))
                .isInstanceOf(NotFoundException.class);

        verify(responseExecutorService, times(1)).executeResponse(incident, ResponseAction.RTH, ResponseAction.LAND);
    }

    @Test
    @DisplayName("Terminal pending action blocks legacy fallback even if incident status still reads PENDING_CONFIRMATION")
    void confirmAction_terminalPendingAction_blocksLegacyFallback() {
        EmergencyIncident incident = buildPendingIncident("inc-term-1");
        when(incidentRepo.findByIdForUpdate("inc-term-1")).thenReturn(Optional.of(incident));
        pendingRepo.save(EmergencyPendingAction.builder()
                .incidentId("inc-term-1")
                .droneId("drone-1")
                .responseAction(ResponseAction.RTH)
                .timeoutAt(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(30))
                .status(PendingActionStatus.CONFIRMED)
                .build());

        assertThatThrownBy(() -> useCase.confirmAction("inc-term-1", true, "atc_late", (t, s) -> batteryProtocol, i -> false))
                .isInstanceOf(NotFoundException.class);

        verify(responseExecutorService, never()).executeResponse(any(), any(), any());
    }

    @Test
    @DisplayName("confirmAction throws NotFoundException without mutating pending row when incident is missing")
    void confirmAction_missingIncidentWithPendingRow_throwsNotFoundWithoutMutatingPending() {
        EmergencyPendingAction persisted = pendingRepo.save(EmergencyPendingAction.builder()
                .incidentId("inc-missing-1")
                .droneId("drone-1")
                .responseAction(ResponseAction.RTH)
                .timeoutAt(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(30))
                .status(PendingActionStatus.PENDING)
                .build());
        when(incidentRepo.findByIdForUpdate("inc-missing-1")).thenReturn(Optional.empty());
        when(incidentRepo.findById("inc-missing-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> useCase.confirmAction("inc-missing-1", true, "atc_1", (t, s) -> batteryProtocol, i -> false))
                .isInstanceOf(NotFoundException.class);

        assertThat(pendingRepo.findByIncidentId("inc-missing-1")).get()
                .extracting(EmergencyPendingAction::getStatus)
                .isEqualTo(PendingActionStatus.PENDING);
        assertThat(persisted.getStatus()).isEqualTo(PendingActionStatus.PENDING);
        verify(responseExecutorService, never()).executeResponse(any(), any(), any());
    }

    @Test
    @DisplayName("handleTimeout after confirmAction does not overwrite CONFIRMED status or re-execute response")
    void handleTimeout_afterConfirmWins_isNoOpAndPreservesConfirmedStatus() {
        EmergencyIncident incident = buildPendingIncident("inc-race-1");
        when(incidentRepo.findByIdForUpdate("inc-race-1")).thenReturn(Optional.of(incident));
        when(incidentRepo.save(any(EmergencyIncident.class))).thenAnswer(inv -> inv.getArgument(0));
        when(incidentMapper.toVm(incident)).thenReturn(mock(EmergencyIncidentVm.class));
        when(protocolMapper.toVm(batteryProtocol)).thenReturn(mock(EmergencyProtocolVm.class));

        useCase.queueForConfirmation(incident, batteryProtocol, ResponseAction.RTH);
        useCase.confirmAction("inc-race-1", true, "atc_fast", (t, s) -> batteryProtocol, i -> false);
        useCase.handleTimeout("inc-race-1");

        assertThat(pendingRepo.findByIncidentId("inc-race-1")).get()
                .extracting(EmergencyPendingAction::getStatus)
                .isEqualTo(PendingActionStatus.CONFIRMED);
        verify(responseExecutorService, times(1)).executeResponse(incident, ResponseAction.RTH, ResponseAction.LAND);
    }

    @Test
    @DisplayName("handleTimeout auto-executes safely with null timer handle and transitions incident to EXECUTING before confirm")
    void handleTimeout_autoExecuteWithoutTimerHandle_transitionsIncidentAndBlocksSubsequentConfirm() {
        EmergencyIncident incident = buildPendingIncident("inc-to-1");
        incident.setResponseAction(null);
        pendingRepo.save(EmergencyPendingAction.builder()
                .incidentId("inc-to-1")
                .droneId("drone-1")
                .responseAction(ResponseAction.DIVERT)
                .fallbackAction(ResponseAction.LAND)
                .autoExecuteOnTimeout(true)
                .timeoutAt(ZonedDateTime.now(ZoneOffset.UTC).minusSeconds(1))
                .status(PendingActionStatus.PENDING)
                .build());
        when(incidentRepo.findByIdForUpdate("inc-to-1")).thenReturn(Optional.of(incident));
        when(incidentRepo.save(any(EmergencyIncident.class))).thenAnswer(inv -> inv.getArgument(0));

        useCase.handleTimeout("inc-to-1");

        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.EXECUTING);
        assertThat(incident.isWasAutoExecuted()).isTrue();
        assertThat(pendingRepo.findByIncidentId("inc-to-1")).get()
                .extracting(EmergencyPendingAction::getStatus)
                .isEqualTo(PendingActionStatus.TIMED_OUT);
        verify(responseExecutorService, times(1)).executeResponse(incident, ResponseAction.DIVERT, ResponseAction.LAND);

        assertThatThrownBy(() -> useCase.confirmAction("inc-to-1", true, "atc_late", (t, s) -> batteryProtocol, i -> false))
                .isInstanceOf(NotFoundException.class);
        verify(responseExecutorService, times(1)).executeResponse(any(), any(), any());
    }

    @Test
    @DisplayName("schedule cancels prior ScheduledFuture when re-scheduling the same incidentId")
    void schedule_existingTimer_cancelsPreviousFuture() {
        EmergencyIncident incident = buildPendingIncident("inc-sched-1");
        timerRegistry.schedule("inc-sched-1", incident, batteryProtocol, 60L, id -> {});
        ScheduledFuture<?> firstFuture = timerRegistry.getHandle("inc-sched-1").future();

        timerRegistry.schedule("inc-sched-1", incident, batteryProtocol, 60L, id -> {});
        ScheduledFuture<?> secondFuture = timerRegistry.getHandle("inc-sched-1").future();

        assertThat(firstFuture.isCancelled()).isTrue();
        assertThat(secondFuture.isCancelled()).isFalse();
    }

    @Test
    @DisplayName("recoverPendingConfirmations cancels orphaned pending rows and continues recovering remaining incidents")
    void recoverPendingConfirmations_cancelsOrphansAndRecoversRemainingIncidents() {
        pendingRepo.save(EmergencyPendingAction.builder()
                .incidentId("inc-orphan-1")
                .droneId("drone-1")
                .responseAction(ResponseAction.RTH)
                .timeoutAt(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(20))
                .status(PendingActionStatus.PENDING)
                .build());
        EmergencyIncident validPersisted = buildPendingIncident("inc-valid-1");
        pendingRepo.save(EmergencyPendingAction.builder()
                .incidentId("inc-valid-1")
                .droneId("drone-2")
                .responseAction(ResponseAction.RTH)
                .timeoutAt(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(25))
                .status(PendingActionStatus.PENDING)
                .build());
        EmergencyIncident unpersistedPending = buildPendingIncident("inc-legacy-1");
        unpersistedPending.setConfirmationTimeoutAt(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(30));

        when(incidentRepo.findById("inc-orphan-1")).thenReturn(Optional.empty());
        when(incidentRepo.findById("inc-valid-1")).thenReturn(Optional.of(validPersisted));
        when(incidentRepo.findByStatusInOrderByDetectedAtDesc(List.of(IncidentStatus.PENDING_CONFIRMATION)))
                .thenReturn(List.of(validPersisted, unpersistedPending));

        timerRegistry.recoverPendingConfirmations((t, s) -> batteryProtocol, id -> {});

        assertThat(pendingRepo.findByIncidentId("inc-orphan-1")).get()
                .extracting(EmergencyPendingAction::getStatus)
                .isEqualTo(PendingActionStatus.CANCELLED);
        assertThat(timerRegistry.getHandle("inc-orphan-1")).isNull();
        assertThat(timerRegistry.getHandle("inc-valid-1")).isNotNull();
        assertThat(timerRegistry.getHandle("inc-legacy-1")).isNotNull();
        assertThat(pendingRepo.findByIncidentId("inc-legacy-1")).isPresent();
    }

    private EmergencyIncident buildPendingIncident(String id) {
        return EmergencyIncident.builder()
                .id(id)
                .droneId("drone-1")
                .flightId("flight-1")
                .emergencyType(EmergencyType.BATTERY_LOW)
                .severity(EmergencySeverity.WARNING)
                .status(IncidentStatus.PENDING_CONFIRMATION)
                .responseAction(ResponseAction.RTH)
                .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                .message("Battery low")
                .build();
    }
}
