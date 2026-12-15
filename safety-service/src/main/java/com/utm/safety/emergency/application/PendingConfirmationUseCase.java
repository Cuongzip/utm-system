package com.utm.safety.emergency.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.PendingConfirmationVm;
import com.utm.safety.emergency.application.PendingActionTimerRegistry.TimerHandle;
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
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class PendingConfirmationUseCase {

    private record TimeoutDecision(
            EmergencyIncident incident, ResponseAction action, ResponseAction fallback, boolean autoExecute) {}
    private record ConfirmDecision(EmergencyIncident incident, ResponseAction action, ResponseAction fallback) {}

    private final EmergencyPendingActionRepository pendingActionRepo;
    private final EmergencyIncidentRepository incidentRepo;
    private final EmergencyIncidentMapper incidentMapper;
    private final EmergencyProtocolMapper protocolMapper;
    private final AlertCommandPort alertPort;
    private final SimpMessagingTemplate messagingTemplate;
    private final ResponseExecutorService responseExecutorService;
    private final EmergencyProtocolMatcher protocolMatcher;
    private final EmergencyAlertPayloadBuilder alertPayloadBuilder;
    private final EmergencyNotificationBroadcaster broadcaster;
    private final EmergencyTransactionSupport txSupport;
    private final PendingActionTimerRegistry timerRegistry;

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
        alertPort.triggerAlert(alertPayloadBuilder.buildProtocolAlert(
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
        TimerHandle handle = timerRegistry.getHandle(incidentId);
        String actor = userId != null && !userId.isBlank() ? userId : "operator";
        ConfirmDecision decision = txSupport.runInTransaction(() -> {
            EmergencyIncident incident = lockIncident(incidentId, handle);
            if (incident == null || incident.getStatus() != IncidentStatus.PENDING_CONFIRMATION) {
                throw new NotFoundException(MessageCode.PENDING_CONFIRMATION_NOT_FOUND, "id", incidentId);
            }
            Optional<EmergencyPendingAction> pendingOpt = pendingActionRepo.findByIncidentId(incidentId);
            if (pendingOpt.isPresent() && pendingOpt.get().getStatus() != PendingActionStatus.PENDING) {
                throw new NotFoundException(MessageCode.PENDING_CONFIRMATION_NOT_FOUND, "id", incidentId);
            }
            EmergencyProtocol protocol = handle != null && handle.protocol() != null
                    ? handle.protocol()
                    : protocolLookup.apply(incident.getEmergencyType(), incident.getSeverity());
            EmergencyPendingAction pending = pendingOpt.orElse(null);
            ZonedDateTime now = ZonedDateTime.now();
            incident.setConfirmedBy(actor);
            incident.setConfirmedAt(now);
            if (approved) {
                ResponseAction action = resolveConfirmAction(incident, pending, protocol);
                ResponseAction fallback = pendingOpt.map(EmergencyPendingAction::getFallbackAction)
                        .orElse(protocol != null ? protocol.getFallbackAction() : null);
                incident.setResponseAction(action);
                incident.setStatus(IncidentStatus.EXECUTING);
                saveIncidentAndSyncVersion(incident);
                if (pending != null) { pending.setStatus(PendingActionStatus.CONFIRMED); pendingActionRepo.save(pending); }
                return new ConfirmDecision(incident, action, fallback);
            }
            incident.setStatus(IncidentStatus.REJECTED);
            incident.setResolvedAt(now);
            incident.setResolvedBy(actor);
            incident.setResolutionNotes("Action rejected by operator");
            txSupport.appendTimeline(incident, "action_rejected", Map.of("operator", actor));
            saveIncidentAndSyncVersion(incident);
            if (pending != null) { pending.setStatus(PendingActionStatus.REJECTED); pendingActionRepo.save(pending); }
            return new ConfirmDecision(incident, null, null);
        });
        timerRegistry.removeAndCancel(incidentId, true);
        EmergencyIncident incident = decision.incident();
        if (approved) {
            if (suppressedCheck.test(incident)) return incidentMapper.toVm(incident);
            responseExecutorService.executeResponse(incident, decision.action(), decision.fallback());
        } else {
            txSupport.runAfterCommit(() -> {
                broadcaster.publishResolvedEvent(incident);
                alertPort.resolveByIncidentId(incidentId, "Emergency action rejected by operator " + actor);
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
        txSupport.runInTransaction(() -> {
            EmergencyIncident persisted = lockIncident(incidentId, handle);
            Optional<EmergencyPendingAction> pendingOpt = pendingActionRepo.findByIncidentId(incidentId)
                    .filter(p -> p.getStatus() == PendingActionStatus.PENDING);
            if (pendingOpt.isEmpty() && handle == null) return null;
            pendingOpt.ifPresent(p -> { p.setStatus(PendingActionStatus.CANCELLED); pendingActionRepo.save(p); });
            if (persisted != null && persisted.getStatus() == IncidentStatus.PENDING_CONFIRMATION) {
                persisted.setStatus(IncidentStatus.ACTIVE);
                persisted.setConfirmationRequired(false);
                persisted.setConfirmationTimeoutAt(null);
                txSupport.appendTimeline(persisted, "pending_confirmation_cancelled", Map.of());
                saveIncidentAndSyncVersion(persisted);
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
                    EmergencyIncident target = lockIncident(pending.getIncidentId(), handle);
                    EmergencyPendingAction current = pendingActionRepo.findByIncidentId(pending.getIncidentId()).orElse(pending);
                    if (current.getStatus() != PendingActionStatus.PENDING) return null;
                    current.setStatus(PendingActionStatus.SUPERSEDED);
                    pendingActionRepo.save(current);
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
                        saveIncidentAndSyncVersion(target);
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
        TimeoutDecision decision = txSupport.runInTransaction(() -> {
            EmergencyIncident incident = lockIncident(incidentId, handle);
            Optional<EmergencyPendingAction> pendingOpt = pendingActionRepo.findByIncidentId(incidentId);
            if (pendingOpt.isEmpty() && handle == null) return null;
            if (pendingOpt.isPresent() && pendingOpt.get().getStatus() != PendingActionStatus.PENDING) return null;
            if (incident == null || incident.getStatus() != IncidentStatus.PENDING_CONFIRMATION) return null;
            EmergencyPendingAction pending = pendingOpt.orElse(null);
            EmergencyProtocol protocol = handle != null ? handle.protocol() : null;
            ResponseAction action = incident.getResponseAction() != null ? incident.getResponseAction()
                    : (pending != null && pending.getResponseAction() != null ? pending.getResponseAction()
                            : (protocol != null && protocol.getResponseAction() != null
                                    ? protocol.getResponseAction() : ResponseAction.LAND));
            ResponseAction fallback = pending != null ? pending.getFallbackAction()
                    : (protocol != null ? protocol.getFallbackAction() : null);
            boolean autoExec = pending != null ? pending.isAutoExecuteOnTimeout()
                    : (protocol != null && protocol.isAutoExecuteOnTimeout());
            if (pending != null) { pending.setStatus(PendingActionStatus.TIMED_OUT); pendingActionRepo.save(pending); }
            if (autoExec) {
                if (Boolean.TRUE.equals(incident.getEstopSafetyGateTriggered()) && action == ResponseAction.ESTOP) {
                    action = ResponseAction.LAND;
                    fallback = null;
                    txSupport.appendTimeline(incident, "estop_safety_gate_timeout_downgraded_to_land",
                            Map.of("originalAction", ResponseAction.ESTOP.name()));
                }
                incident.setWasAutoExecuted(true);
                incident.setStatus(IncidentStatus.EXECUTING);
                incident.setResponseAction(action);
                txSupport.appendTimeline(incident, "confirmation_timeout_auto_executed",
                        Map.of("action", action != null ? action.name() : ResponseAction.LAND.name()));
                saveIncidentAndSyncVersion(incident);
                return new TimeoutDecision(incident, action, fallback, true);
            }
            incident.setStatus(IncidentStatus.ESCALATED);
            txSupport.appendTimeline(incident, "confirmation_timeout_escalated", Map.of());
            saveIncidentAndSyncVersion(incident);
            return new TimeoutDecision(incident, null, null, false);
        });
        if (decision == null) return;
        if (decision.autoExecute()) {
            responseExecutorService.executeResponse(decision.incident(), decision.action(), decision.fallback());
        } else {
            broadcaster.broadcastDecisionIncident(decision.incident());
        }
    }

    private EmergencyIncident lockIncident(String incidentId, TimerHandle handle) {
        return incidentRepo.findByIdForUpdate(incidentId)
                .or(() -> incidentRepo.findById(incidentId))
                .orElse(handle != null ? handle.snapshot() : null);
    }

    private void saveIncidentAndSyncVersion(EmergencyIncident incident) {
        EmergencyIncident saved = incidentRepo.save(incident);
        if (saved != null && saved != incident && saved.getVersion() != null) {
            incident.setVersion(saved.getVersion());
        }
    }

    private static ResponseAction resolveConfirmAction(
            EmergencyIncident incident, EmergencyPendingAction pending, EmergencyProtocol protocol) {
        if (incident.getLostC2ProcedureApplied() != null && incident.getResponseAction() != null) {
            return incident.getResponseAction();
        }
        if (protocol != null && protocol.getResponseAction() != null) return protocol.getResponseAction();
        if (pending != null && pending.getResponseAction() != null) return pending.getResponseAction();
        return incident.getResponseAction() != null ? incident.getResponseAction() : ResponseAction.LAND;
    }

    public void destroy() {
        timerRegistry.destroy();
    }
}
