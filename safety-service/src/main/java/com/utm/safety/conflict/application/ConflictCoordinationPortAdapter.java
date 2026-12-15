package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.ActiveConflictSummary;
import com.utm.safety.conflict.api.ConflictCoordinationPort;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictResolvePostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class ConflictCoordinationPortAdapter implements ConflictCoordinationPort {

    private final ConflictService conflictService;
    private final TransactionTemplate requiresNewTxTemplate;

    public ConflictCoordinationPortAdapter(
            ConflictService conflictService,
            ObjectProvider<PlatformTransactionManager> txManagerProvider) {
        this.conflictService = conflictService;
        PlatformTransactionManager txManager = txManagerProvider != null ? txManagerProvider.getIfAvailable() : null;
        if (txManager != null) {
            TransactionTemplate template = new TransactionTemplate(txManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTxTemplate = template;
        } else {
            this.requiresNewTxTemplate = null;
        }
    }

    public static ConflictCoordinationPortAdapter createForTest(
            ConflictService conflictService,
            PlatformTransactionManager txManager) {
        ObjectProvider<PlatformTransactionManager> provider = new ObjectProvider<>() {
            @Override
            public PlatformTransactionManager getIfAvailable() {
                return txManager;
            }
        };
        return new ConflictCoordinationPortAdapter(conflictService, provider);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ActiveConflictSummary> getActiveConflicts() {
        List<ConflictVm> active = conflictService.getActiveConflicts();
        if (active == null || active.isEmpty()) {
            return List.of();
        }
        return active.stream()
                .map(c -> new ActiveConflictSummary(
                        c.id(),
                        c.primaryFlightId(),
                        c.secondaryFlightId(),
                        c.conflictType() != null ? c.conflictType().getValue() : null,
                        c.severity() != null ? c.severity().getValue() : null,
                        c.status() != null ? c.status().getValue() : null))
                .toList();
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions,
            boolean pairwiseOnly,
            boolean markForesightApplied) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        String cleanFlightId = flightId.trim();
        String cleanPartnerId = (partnerFlightId != null && !partnerFlightId.isBlank()) ? partnerFlightId.trim() : null;
        String resolvedStrategy = (strategy != null && !strategy.isBlank()) ? strategy.trim() : "auto_cleared";

        List<ConflictVm> activeConflicts = conflictService.getActiveConflicts();
        if (activeConflicts == null || activeConflicts.isEmpty()) {
            return;
        }
        for (ConflictVm conflict : activeConflicts) {
            if (conflict == null || conflict.id() == null) {
                continue;
            }
            if (pairwiseOnly && (conflict.secondaryFlightId() == null || conflict.secondaryFlightId().isBlank())) {
                continue;
            }
            boolean matchesPrimary = cleanFlightId.equals(conflict.primaryFlightId())
                    || cleanFlightId.equals(conflict.secondaryFlightId());
            if (!matchesPrimary) {
                continue;
            }
            if (cleanPartnerId != null
                    && !cleanPartnerId.equals(conflict.primaryFlightId())
                    && !cleanPartnerId.equals(conflict.secondaryFlightId())) {
                continue;
            }
            Map<String, Object> actionMeta = new LinkedHashMap<>();
            actionMeta.put("appliedForesightStrategy", resolvedStrategy);
            if (markForesightApplied) {
                actionMeta.put("appliedBy", "foresight_4d");
                actionMeta.put("actingFlightId", cleanFlightId);
            }
            if (actions != null) {
                actionMeta.putAll(actions);
            }
            ConflictResolvePostVm resolveVm = new ConflictResolvePostVm(resolvedStrategy, actionMeta);
            try {
                if (requiresNewTxTemplate != null) {
                    requiresNewTxTemplate.executeWithoutResult(
                            status -> conflictService.resolveConflict(conflict.id(), resolveVm, "foresight_4d"));
                } else {
                    conflictService.resolveConflict(conflict.id(), resolveVm, "foresight_4d");
                }
            } catch (Exception ex) {
                log.warn("In-process conflict resolution failed for conflict '{}': {}", conflict.id(), ex.getMessage());
            }
        }
    }
}
