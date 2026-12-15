package com.utm.emergency.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.emergency.api.viewmodel.incident.PendingConfirmationVm;
import com.utm.emergency.application.PendingActionTimerRegistry.TimerHandle;
import com.utm.emergency.domain.model.EmergencySeverity;
import com.utm.emergency.domain.model.EmergencyType;
import com.utm.emergency.domain.model.IncidentStatus;
import com.utm.emergency.domain.model.PendingActionStatus;
import com.utm.emergency.domain.model.ResponseAction;
import com.utm.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.emergency.infrastructure.client.AlertClientService;
import com.utm.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.emergency.infrastructure.mapper.EmergencyProtocolMapper;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyPendingAction;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.emergency.infrastructure.persistence.repository.EmergencyPendingActionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Predicate;

@Component
@Slf4j
public class PendingConfirmationUseCase {

    private record TimeoutDecision(
            EmergencyIncident incident, ResponseAction action, ResponseAction fallback, boolean autoExecute) {
    }

    private final EmergencyPendingActionRepository pendingActionRepo;
    private final EmergencyIncidentRepository incidentRepo;
    private final EmergencyIncidentMapper incidentMapper;
    private final EmergencyProtocolMapper protocolMapper;
    private final AlertClientService alertClient;
    private final SimpMessagingTemplate messagingTemplate;
    private final ResponseExecutorService responseExecutorService;
    private final EmergencyProtocolMatcher protocolMatcher;
    private final EmergencyAlertPayloadBuilder alertPayloadBuilder;
    private final EmergencyNotificationBroadcaster broadcaster;
    private final EmergencyTransactionSupport txSupport;
    private final PendingActionTimerRegistry timerRegistry;

    public PendingConfirmationUseCase(
            EmergencyPendingActionRepository pendingActionRepo,
            EmergencyIncidentRepository incidentRepo,
            EmergencyIncidentMapper incidentMapper,
            EmergencyProtocolMapper protocolMapper,
            AlertClientService alertClient,
            SimpMessagingTemplate messagingTemplate,
            ResponseExecutorService responseExecutorService,
            EmergencyProtocolMatcher protocolMatcher,
            EmergencyAlertPayloadBuilder alertPayloadBuilder,
            EmergencyNotificationBroadcaster broadcaster,
            EmergencyTransactionSupport txSupport,
            PendingActionTimerRegistry timerRegistry) {
        this.pendingActionRepo = pendingActionRepo;
        this.incidentRepo = incidentRepo;
        this.incidentMapper = incidentMapper;
        this.protocolMapper = protocolMapper;
        this.alertClient = alertClient;
        this.messagingTemplate = messagingTemplate;
        this.responseExecutorService = responseExecutorService;
        this.protocolMatcher = protocolMatcher;
        this.alertPayloadBuilder = alertPayloadBuilder;
        this.broadcaster = broadcaster;
        this.txSupport = txSupport;
        this.timerRegistry = timerRegistry;
    }

    public void recoverPendingConfirmations(BiFunction<EmergencyType, EmergencySeverity, EmergencyProtocol> protocolLookup) {
        timerRegistry.recoverPendingConfirmations(protocolLookup, this::handleTimeout);
    }

    public List<PendingConfirmationVm> getPendingConfirmations(
            BiFunction<EmergencyType, EmergencySeverity, EmergencyProtocol> protocolLookup) {
        List<EmergencyPendingAction> pending = pendingActionRepo.findByStatusOrderByTimeoutAtAsc(PendingActionStatus.PENDING);
        if (pending == null || pending.isEmpty()) return List.of();
        return pending.stream().map(pa -> {
            TimerHandle handle = timerRegistry.getHandle(pa.getIncidentId());
            EmergencyIncident incident = incidentRepo.findById(pa.getIncidentId())
                    .orElse(handle != null ? handle.snapshot() : null);
            EmergencyProtocol protocol = handle != null && handle.protocol() != null
                    ? handle.protocol()
                    : (incident != null ? protocolLookup.apply(incident.getEmergencyType(), incident.getSeverity()) : null);
            return new PendingConfirmationVm(
                    pa.getIncidentId(),
                    incident != null ? incidentMapper.toVm(incident) : null,
                    protocol != null ? protocolMapper.toVm(protocol) : null,
                    pa.getTimeoutAt());
        }).toList();
    }

    public void queueForConfirmation(EmergencyIncident incident, EmergencyProtocol protocol, ResponseAction effectiveAction) {
        int timeoutSec = protocol.getConfirmationTimeoutSeconds() > 0 ? protocol.getConfirmationTimeoutSeconds() : 30;
        ZonedDateTime timeoutAt = ZonedDateTime.now().plusSeconds(timeoutSec);
        ResponseAction resolvedAction = effectiveAction != null ? effectiveAction : protocol.getResponseAction();

        incident.setStatus(IncidentStatus.PENDING_CONFIRMATION);
        incident.setConfirmationRequired(true);
        incident.setConfirmationTimeoutAt(timeoutAt);
        incident.setResponseAction(resolvedAction);
        txSupport.appendTimeline(incident, "awaiting_confirmation",
                Map.of("action", resolvedAction.name(), "timeoutSeconds", timeoutSec));
        txSupport.runInTransaction(() -> {
            incidentRepo.save(incident);
            timerRegistry.upsertPendingRecord(incident, protocol, resolvedAction, timeoutAt);
            return null;
        });

        PendingConfirmationVm pendingVm = new PendingConfirmationVm(
                incident.getId(), incidentMapper.toVm(incident), protocolMapper.toVm(protocol), timeoutAt);
        txSupport.runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/pending", pendingVm));
        broadcaster.broadcastDecisionIncident(incident);
        alertClient.publishAlert(alertPayloadBuilder.buildProtocolAlert(
                incident, protocol,
                "CRITICAL EMERGENCY: Action " + resolvedAction + " awaits confirmation. Timeout in " + timeoutSec + "s",
                "ALERT_CONFIRMATION_REQUIRED",
                Map.of("action", resolvedAction.name(), "timeoutSec", timeoutSec)));
        timerRegistry.schedule(incident.getId(), incident, protocol, timeoutSec, this::handleTimeout);
    }

    public EmergencyIncidentVm confirmAction(
            String incidentId, boolean approved, String userId,
            BiFunction<EmergencyType, EmergencySeverity, EmergencyProtocol> protocolLookup,
            Predicate<EmergencyIncident> suppressedCheck) {
        TimerHandle handle = timerRegistry.removeAndCancel(incidentId, true);
        Optional<EmergencyPendingAction> pendingOpt = pendingActionRepo.findByIncidentId(incidentId)
                .filter(p -> p.getStatus() == PendingActionStatus.PENDING);

        EmergencyIncident incident;
        EmergencyProtocol protocol;
        if (pendingOpt.isPresent()) {
            incident = incidentRepo.findById(incidentId).orElse(handle != null ? handle.snapshot() : null);
            protocol = handle != null && handle.protocol() != null
                    ? handle.protocol()
                    : (incident != null ? protocolLookup.apply(incident.getEmergencyType(), incident.getSeverity()) : null);
            EmergencyPendingAction pending = pendingOpt.get();
            pending.setStatus(approved ? PendingActionStatus.CONFIRMED : PendingActionStatus.REJECTED);
            txSupport.runInTransaction(() -> pendingActionRepo.save(pending));
        } else {
            incident = incidentRepo.findById(incidentId)
                    .filter(existing -> existing.getStatus() == IncidentStatus.PENDING_CONFIRMATION)
                    .orElseThrow(() -> new NotFoundException(MessageCode.PENDING_CONFIRMATION_NOT_FOUND, "id", incidentId));
            protocol = protocolLookup.apply(incident.getEmergencyType(), incident.getSeverity());
        }

        String actor = userId != null && !userId.isBlank() ? userId : "operator";
        incident.setConfirmedBy(actor);
        incident.setConfirmedAt(ZonedDateTime.now());
        if (approved) {
            ResponseAction action = (incident.getLostC2ProcedureApplied() != null && incident.getResponseAction() != null)
                    ? incident.getResponseAction()
                    : (protocol != null ? protocol.getResponseAction()
                            : (incident.getResponseAction() != null ? incident.getResponseAction() : ResponseAction.LAND));
            ResponseAction fallback = pendingOpt.map(EmergencyPendingAction::getFallbackAction)
                    .orElse(protocol != null ? protocol.getFallbackAction() : null);
            incident.setResponseAction(action);
            if (suppressedCheck.test(incident)) return incidentMapper.toVm(incident);
            responseExecutorService.executeResponse(incident, action, fallback);
        } else {
            incident.setStatus(IncidentStatus.REJECTED);
            incident.setResolvedAt(ZonedDateTime.now());
            incident.setResolvedBy(actor);
            incident.setResolutionNotes("Action rejected by operator");
            txSupport.appendTimeline(incident, "action_rejected", Map.of("operator", actor));
            txSupport.runInTransaction(() -> incidentRepo.save(incident));
            txSupport.runAfterCommit(() -> {
                broadcaster.publishResolvedEvent(incident);
                alertClient.resolveAlertsByIncident(incidentId, "Emergency action rejected by operator " + actor);
            });
        }
        Map<String, Object> payload = Map.of(
                "incidentId", incidentId, "approved", approved, "confirmedBy", actor,
                "action", incident.getResponseAction() != null ? incident.getResponseAction().name() : "");
        txSupport.runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/confirmed", (Object) payload));
        broadcaster.broadcastDecisionIncident(incident);
        return incidentMapper.toVm(incident);
    }

    public void cancelPendingConfirmation(String incidentId) {
        if (incidentId == null || incidentId.isBlank()) return;
        TimerHandle handle = timerRegistry.removeAndCancel(incidentId, false);
        Optional<EmergencyPendingAction> pendingOpt = pendingActionRepo.findByIncidentId(incidentId)
                .filter(p -> p.getStatus() == PendingActionStatus.PENDING);
        if (pendingOpt.isEmpty() && handle == null) return;
        txSupport.runInTransaction(() -> {
            pendingOpt.ifPresent(p -> { p.setStatus(PendingActionStatus.CANCELLED); pendingActionRepo.save(p); });
            EmergencyIncident persisted = incidentRepo.findById(incidentId).orElse(handle != null ? handle.snapshot() : null);
            if (persisted != null && persisted.getStatus() == IncidentStatus.PENDING_CONFIRMATION) {
                persisted.setStatus(IncidentStatus.ACTIVE);
                persisted.setConfirmationRequired(false);
                persisted.setConfirmationTimeoutAt(null);
                txSupport.appendTimeline(persisted, "pending_confirmation_cancelled", Map.of());
                incidentRepo.save(persisted);
            }
            return null;
        });
    }

    public void cancelLowerRankPendingConfirmations(EmergencyIncident incoming, ResponseAction primaryAction) {
        if (incoming == null || incoming.getDroneId() == null || incoming.getDroneId().isBlank()) return;
        List<EmergencyPendingAction> pendingForDrone = pendingActionRepo.findByDroneIdAndStatus(
                incoming.getDroneId(), PendingActionStatus.PENDING);
        if (pendingForDrone == null || pendingForDrone.isEmpty()) return;
        int incomingRank = protocolMatcher.actionSafetyRank(primaryAction);
        for (EmergencyPendingAction pending : pendingForDrone) {
            if (Objects.equals(pending.getIncidentId(), incoming.getId())) continue;
            if (protocolMatcher.actionSafetyRank(pending.getResponseAction()) < incomingRank) {
                TimerHandle handle = timerRegistry.removeAndCancel(pending.getIncidentId(), false);
                EmergencyIncident superseded = txSupport.runInTransaction(() -> {
                    pending.setStatus(PendingActionStatus.SUPERSEDED);
                    pendingActionRepo.save(pending);
                    EmergencyIncident target = incidentRepo.findById(pending.getIncidentId())
                            .orElse(handle != null ? handle.snapshot() : null);
                    if (target != null && target.getStatus() == IncidentStatus.PENDING_CONFIRMATION) {
                        target.setStatus(IncidentStatus.RESOLVED);
                        target.setConfirmationRequired(false);
                        target.setConfirmationTimeoutAt(null);
                        target.setResolvedAt(ZonedDateTime.now());
                        target.setResolvedBy("system");
                        target.setResolutionNotes("Superseded by higher-priority emergency "
                                + (incoming.getEmergencyType() != null ? incoming.getEmergencyType().name() : "") + " (" + primaryAction + ")");
                        txSupport.appendTimeline(target, "pending_confirmation_superseded", Map.of(
                                "supersedingIncidentId", incoming.getId() != null ? incoming.getId() : "",
                                "supersedingAction", primaryAction != null ? primaryAction.name() : ""));
                        incidentRepo.save(target);
                        return target;
                    }
                    return null;
                });
                if (superseded != null) broadcaster.broadcastDecisionIncident(superseded);
            }
        }
    }

    public void handleTimeout(String incidentId) {
        TimerHandle handle = timerRegistry.removeHandle(incidentId);
        Optional<EmergencyPendingAction> pendingOpt = pendingActionRepo.findByIncidentId(incidentId)
                .filter(p -> p.getStatus() == PendingActionStatus.PENDING);
        if (pendingOpt.isEmpty() && handle == null) return;
        TimeoutDecision decision = txSupport.runInTransaction(() -> {
            EmergencyPendingAction pending = pendingOpt.orElse(null);
            if (pending != null) { pending.setStatus(PendingActionStatus.TIMED_OUT); pendingActionRepo.save(pending); }
            EmergencyIncident incident = incidentRepo.findByIdForUpdate(incidentId)
                    .or(() -> incidentRepo.findById(incidentId))
                    .orElse(handle != null ? handle.snapshot() : null);
            if (incident == null || incident.getStatus() != IncidentStatus.PENDING_CONFIRMATION) return null;
            ResponseAction action = incident.getResponseAction() != null ? incident.getResponseAction()
                    : (pending != null ? pending.getResponseAction() : handle.protocol().getResponseAction());
            ResponseAction fallback = pending != null ? pending.getFallbackAction()
                    : (handle != null && handle.protocol() != null ? handle.protocol().getFallbackAction() : null);
            boolean autoExec = pending != null ? pending.isAutoExecuteOnTimeout()
                    : (handle != null && handle.protocol() != null && handle.protocol().isAutoExecuteOnTimeout());
            if (autoExec) {
                if (Boolean.TRUE.equals(incident.getEstopSafetyGateTriggered()) && action == ResponseAction.ESTOP) {
                    action = ResponseAction.LAND;
                    fallback = null;
                    txSupport.appendTimeline(incident, "estop_safety_gate_timeout_downgraded_to_land",
                            Map.of("originalAction", ResponseAction.ESTOP.name()));
                }
                incident.setWasAutoExecuted(true);
                txSupport.appendTimeline(incident, "confirmation_timeout_auto_executed",
                        Map.of("action", action != null ? action.name() : ResponseAction.LAND.name()));
                return new TimeoutDecision(incident, action, fallback, true);
            }
            incident.setStatus(IncidentStatus.ESCALATED);
            txSupport.appendTimeline(incident, "confirmation_timeout_escalated", Map.of());
            incidentRepo.save(incident);
            return new TimeoutDecision(incident, null, null, false);
        });
        if (decision == null) return;
        if (decision.autoExecute()) {
            responseExecutorService.executeResponse(decision.incident(), decision.action(), decision.fallback());
        } else {
            broadcaster.broadcastDecisionIncident(decision.incident());
        }
    }

    public void destroy() {
        timerRegistry.destroy();
    }
}
