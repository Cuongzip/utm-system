package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.application.PairConflictSideEffectDispatcher.ResolvedConflictContext;
import com.utm.safety.conflict.application.port.ConflictStateStore;
import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

@Component
@Slf4j
public class PairConflictResolutionHandler {

    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED, ConflictStatus.NOTIFIED, ConflictStatus.ACKNOWLEDGED, ConflictStatus.RESOLVING);

    private record LiveAutoResolveResult(
            List<ResolvedConflictContext> contexts,
            boolean flightACleared,
            boolean flightBCleared) {
    }

    private final ConflictRepository conflictRepository;
    private final ConflictDetectionMapper conflictDetectionMapper;
    private final ConflictStateStore stateStore;
    private final LiveSeparationEvaluator separationEvaluator;
    private final PairPersistencePolicy persistencePolicy;
    private final PairConflictSideEffectDispatcher sideEffectDispatcher;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;
    private final Clock clock;

    public PairConflictResolutionHandler(
            ConflictRepository conflictRepository,
            ConflictDetectionMapper conflictDetectionMapper,
            ConflictStateStore stateStore,
            LiveSeparationEvaluator separationEvaluator,
            PairPersistencePolicy persistencePolicy,
            PairConflictSideEffectDispatcher sideEffectDispatcher,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider,
            Clock clock) {
        this.conflictRepository = conflictRepository;
        this.conflictDetectionMapper = conflictDetectionMapper;
        this.stateStore = stateStore;
        this.separationEvaluator = separationEvaluator;
        this.persistencePolicy = persistencePolicy;
        this.sideEffectDispatcher = sideEffectDispatcher;
        this.transactionTemplateProvider = transactionTemplateProvider;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public void autoResolvePairConflictsLive(
            String flightAId, String flightBId, List<FlightBriefVm> activeFlights,
            String reason, boolean allowResolveAcas, SeparationThresholds thresholds) {
        LiveAutoResolveResult outcome = runInTransaction(() -> {
            List<Conflict> active = conflictRepository.findActiveBetweenFlights(flightAId, flightBId, ACTIVE_STATUSES);
            List<ResolvedConflictContext> contexts = new ArrayList<>();
            Set<String> resolvedIds = new HashSet<>();
            for (Conflict existing : active) {
                if ((!allowResolveAcas && isAlreadyAcasResolving(existing)) || isWithinHysteresisHold(existing, thresholds)) {
                    continue;
                }
                contexts.add(toResolvedContext(existing));
                if (existing.getId() != null) {
                    resolvedIds.add(existing.getId());
                }
                conflictDetectionMapper.resolveConflictAuto(existing, "SYSTEM_AUTO");
                conflictRepository.save(existing);
                log.info("LIVE CONFLICT AUTO-RESOLVED: Conflict {} ({})", existing.getId(), reason);
            }
            if (contexts.isEmpty()) {
                return new LiveAutoResolveResult(contexts, false, false);
            }
            return new LiveAutoResolveResult(
                    contexts,
                    !hasRemainingActivePairConflicts(flightAId, resolvedIds),
                    !hasRemainingActivePairConflicts(flightBId, resolvedIds));
        });
        if (outcome != null) {
            if (outcome.flightACleared()) stateStore.clearActivePairFlight(flightAId);
            if (outcome.flightBCleared()) stateStore.clearActivePairFlight(flightBId);
            for (ResolvedConflictContext ctx : outcome.contexts()) {
                stateStore.clearSnapshotThrottle(ctx.conflictId());
                sideEffectDispatcher.handlePostClearOfConflict(ctx, activeFlights, reason);
            }
        }
    }

    public int resolveScanPairConflicts(
            List<Conflict> activeConflicts, List<FlightBriefVm> activeFlights,
            String reason, double distHoriz, double distVert) {
        List<ResolvedConflictContext> contexts = runInTransaction(() -> {
            List<ResolvedConflictContext> list = new ArrayList<>();
            for (Conflict existing : activeConflicts) {
                list.add(toResolvedContext(existing));
                conflictDetectionMapper.resolveConflictAuto(existing, "SYSTEM_AUTO");
                conflictRepository.save(existing);
            }
            return list;
        });
        int resolvedCount = 0;
        if (contexts != null) {
            for (int i = 0; i < contexts.size(); i++) {
                ResolvedConflictContext ctx = contexts.get(i);
                stateStore.clearSnapshotThrottle(ctx.conflictId());
                resolvedCount++;
                sideEffectDispatcher.handlePostClearOfConflict(ctx, activeFlights, reason);
                if (distHoriz >= 0.0 && distVert >= 0.0) {
                    log.info("CONFLICT AUTO-RESOLVED: Conflict {} cleared safe separation buffer (dist: {}m, vert: {}m)",
                            activeConflicts.get(i).getId(), Math.round(distHoriz), Math.round(distVert));
                } else {
                    log.info("CONFLICT AUTO-RESOLVED: Conflict {} ({})", activeConflicts.get(i).getId(), reason);
                }
            }
        }
        return resolvedCount;
    }

    public ResolvedConflictContext resolveOrphanedConflict(Conflict open) {
        return runInTransaction(() -> {
            ResolvedConflictContext ctx = toResolvedContext(open);
            conflictDetectionMapper.resolveConflictAuto(open, "SYSTEM_AUTO");
            conflictRepository.save(open);
            return ctx;
        });
    }

    public boolean isAlreadyAcasResolving(Conflict conflict) {
        if (conflict == null) return false;
        if (conflict.getStatus() == ConflictStatus.RESOLVING) return true;
        Map<String, Object> actions = conflict.getResolutionActions();
        return actions != null && "ACAS_COORDINATED_VERTICAL".equals(actions.get("mode"));
    }

    public boolean isWithinHysteresisHold(Conflict conflict, SeparationThresholds thresholds) {
        if (conflict == null) return false;
        Instant detectedAt = conflict.getDetectedAt() != null ? conflict.getDetectedAt().toInstant() : null;
        Instant pairLast = (conflict.getPrimaryFlightId() != null && conflict.getSecondaryFlightId() != null)
                ? stateStore.getPairLastConflict(
                        separationEvaluator.canonicalPairKey(conflict.getPrimaryFlightId(), conflict.getSecondaryFlightId()))
                : null;
        return persistencePolicy.isWithinHysteresisHold(detectedAt, pairLast, clock.instant(), thresholds.daaHysteresisTimeSec());
    }

    private boolean hasRemainingActivePairConflicts(String flightId, Set<String> justResolvedIds) {
        if (flightId == null || flightId.isBlank()) return false;
        List<Conflict> remaining = conflictRepository.findActivePairConflictsForFlight(flightId, ACTIVE_STATUSES);
        return remaining != null && remaining.stream()
                .anyMatch(c -> c != null && (c.getId() == null || !justResolvedIds.contains(c.getId())));
    }

    private ResolvedConflictContext toResolvedContext(Conflict c) {
        if (c == null) return new ResolvedConflictContext(null, null, null, false, Map.of());
        Map<String, Object> copy = c.getResolutionActions() != null ? new LinkedHashMap<>(c.getResolutionActions()) : Map.of();
        return new ResolvedConflictContext(c.getId(), c.getPrimaryFlightId(), c.getSecondaryFlightId(),
                isAlreadyAcasResolving(c), copy);
    }

    private <T> T runInTransaction(Supplier<T> supplier) {
        TransactionTemplate tt = transactionTemplateProvider != null ? transactionTemplateProvider.getIfAvailable() : null;
        return tt != null ? tt.execute(status -> supplier.get()) : supplier.get();
    }
}
