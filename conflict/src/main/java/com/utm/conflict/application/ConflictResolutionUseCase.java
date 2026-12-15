package com.utm.conflict.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.conflict.api.viewmodel.conflict.ConflictResolvePostVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictVm;
import com.utm.conflict.application.ConflictAutoResumeCoordinator.DispatchedCommandContext;
import com.utm.conflict.domain.model.ConflictStatus;
import com.utm.conflict.domain.model.ResolutionStrategy;
import com.utm.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.conflict.infrastructure.client.ConflictAlertClient;
import com.utm.conflict.infrastructure.client.ConflictEmergencyClient;
import com.utm.conflict.infrastructure.mapper.ConflictMapper;
import com.utm.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.conflict.infrastructure.persistence.repository.ConflictRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@Slf4j
public class ConflictResolutionUseCase {

    private final ConflictRepository conflictRepository;
    private final ConflictMapper conflictMapper;
    private final ConflictAlertClient alertClient;
    private final ConflictEmergencyClient emergencyClient;
    private final ConflictAutoResumeCoordinator autoResumeCoordinator;
    private final ResolutionRuleAdvisor resolutionRuleAdvisor;
    private final ObjectProvider<ConflictDetectionService> conflictDetectionServiceProvider;

    public ConflictResolutionUseCase(
            ConflictRepository conflictRepository,
            ConflictMapper conflictMapper,
            ConflictAlertClient alertClient,
            ConflictEmergencyClient emergencyClient,
            ConflictAutoResumeCoordinator autoResumeCoordinator,
            ResolutionRuleAdvisor resolutionRuleAdvisor,
            ObjectProvider<ConflictDetectionService> conflictDetectionServiceProvider) {
        this.conflictRepository = conflictRepository;
        this.conflictMapper = conflictMapper;
        this.alertClient = alertClient;
        this.emergencyClient = emergencyClient;
        this.autoResumeCoordinator = autoResumeCoordinator;
        this.resolutionRuleAdvisor = resolutionRuleAdvisor;
        this.conflictDetectionServiceProvider = conflictDetectionServiceProvider;
    }

    @Transactional
    public ConflictVm resolveConflict(String id, ConflictResolvePostVm resolveVm, String resolvedBy) {
        Conflict conflict = conflictRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", id));
        if (conflict.getStatus() == ConflictStatus.RESOLVED) {
            throw new BadRequestException(MessageCode.CONFLICT_ALREADY_RESOLVED, "id", id);
        }
        ResolutionStrategy parsedStrategy = ResolutionStrategy.fromValue(resolveVm.strategy());
        if (parsedStrategy == null) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Unsupported conflict resolution strategy: " + resolveVm.strategy());
        }
        boolean wasAcasResolving = conflict.getStatus() == ConflictStatus.RESOLVING
                || (conflict.getResolutionActions() != null
                        && "ACAS_COORDINATED_VERTICAL".equals(conflict.getResolutionActions().get("mode")));
        Map<String, Object> prevActions = conflict.getResolutionActions() != null
                ? new LinkedHashMap<>(conflict.getResolutionActions()) : Map.of();
        Map<String, Object> actionsCopy = resolveVm.actions() != null
                ? new LinkedHashMap<>(resolveVm.actions()) : Map.of();

        conflictMapper.markResolved(conflict, parsedStrategy, actionsCopy,
                resolvedBy != null && !resolvedBy.isBlank() ? resolvedBy : "operator", ZonedDateTime.now());
        Conflict saved = conflictRepository.save(conflict);
        log.info("Conflict {} successfully marked as resolved by {} with strategy {}",
                id, conflict.getResolvedBy(), conflict.getResolutionStrategy());

        ResolutionStrategy strategy = saved.getResolutionStrategy() != null ? saved.getResolutionStrategy() : parsedStrategy;
        String primaryFlightId = saved.getPrimaryFlightId();
        String secondaryFlightId = saved.getSecondaryFlightId();
        String resolvedByActor = saved.getResolvedBy() != null ? saved.getResolvedBy() : "operator";
        int tcpaSec = saved.getTimeToConflictSec() != null && saved.getTimeToConflictSec() > 0
                ? saved.getTimeToConflictSec() : 35;
        int clearanceSec = resolutionRuleAdvisor.computeClearanceDelaySeconds(strategy, actionsCopy, tcpaSec);

        ConflictDetectionService detector = conflictDetectionServiceProvider != null
                ? conflictDetectionServiceProvider.getIfAvailable() : null;
        if (detector != null && strategy != ResolutionStrategy.AUTO_CLEARED
                && secondaryFlightId != null && !secondaryFlightId.isBlank()) {
            detector.registerResolutionGraceWindow(primaryFlightId, secondaryFlightId, Math.max(45L, clearanceSec + 30L));
        }

        boolean appliedByForesight = "foresight_4d".equalsIgnoreCase(String.valueOf(actionsCopy.get("appliedBy")).trim());
        runAfterCommit(() -> {
            if (!appliedByForesight) {
                Object targetObj = actionsCopy.get("targetFlightId");
                String dispatchFlightId = targetObj != null && !String.valueOf(targetObj).isBlank()
                        ? String.valueOf(targetObj).trim()
                        : (saved.getGiveWayFlightId() != null && !saved.getGiveWayFlightId().isBlank()
                                ? saved.getGiveWayFlightId().trim() : primaryFlightId);
                String partnerFlightId = (secondaryFlightId != null && secondaryFlightId.equals(dispatchFlightId))
                        ? primaryFlightId : secondaryFlightId;
                DispatchedCommandContext dispatched = autoResumeCoordinator.dispatchResolutionCommand(
                        saved.getId(), dispatchFlightId, strategy, actionsCopy);
                if (dispatched != null && resolutionRuleAdvisor.shouldScheduleAutoResume(strategy)) {
                    autoResumeCoordinator.scheduleAutoResume(saved.getId(), dispatchFlightId, partnerFlightId,
                            dispatched.droneId(), strategy, dispatched.arrivalHubId(), clearanceSec,
                            ConflictAutoResumeCoordinator.AUTO_RESUME_MAX_DEFERRALS);
                }
                if (wasAcasResolving) {
                    autoResumeCoordinator.scheduleSecondaryAcasPartnerResume(
                            saved.getId(), dispatchFlightId, partnerFlightId, prevActions, clearanceSec);
                }
            } else if (wasAcasResolving) {
                Object actingObj = actionsCopy.get("actingFlightId");
                String rawActing = actingObj != null ? String.valueOf(actingObj).trim() : "";
                String actingFlightId = !rawActing.isEmpty() ? rawActing : primaryFlightId;
                String partnerFlightId = (secondaryFlightId != null && secondaryFlightId.equals(actingFlightId))
                        ? primaryFlightId : secondaryFlightId;
                autoResumeCoordinator.scheduleSecondaryAcasPartnerResume(
                        saved.getId(), actingFlightId, partnerFlightId, prevActions, clearanceSec);
            }
            String resolutionNotes = "Conflict resolved by " + resolvedByActor;
            if (alertClient != null) {
                alertClient.autoResolveByConflict(saved.getId(), resolutionNotes);
            }
            if (emergencyClient != null) {
                emergencyClient.autoResolveByConflict(saved.getId(), resolutionNotes);
            }
        });
        return conflictMapper.toVm(saved);
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
