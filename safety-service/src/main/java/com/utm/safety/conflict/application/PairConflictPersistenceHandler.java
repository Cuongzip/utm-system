package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.application.port.ConflictStateStore;
import com.utm.safety.conflict.domain.model.AcasVerticalPlan;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.PairSeparationAssessment;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@Component
public class PairConflictPersistenceHandler {

    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED, ConflictStatus.NOTIFIED, ConflictStatus.ACKNOWLEDGED, ConflictStatus.RESOLVING);

    public record PairEvaluationOutcome(
            String conflictId,
            boolean newlyCreated,
            boolean shouldAlert,
            boolean shouldTriggerEmergency,
            boolean shouldExecuteAcas) {
    }

    private final ConflictRepository conflictRepository;
    private final ConflictSnapshotService conflictSnapshotService;
    private final ConflictDetectionMapper conflictDetectionMapper;
    private final ConflictStateStore stateStore;
    private final ConflictDomainAdapter domainAdapter;
    private final LiveSeparationEvaluator separationEvaluator;
    private final PairPersistencePolicy persistencePolicy;
    private final PairConflictResolutionHandler resolutionHandler;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;
    private final Clock clock;

    public PairConflictPersistenceHandler(
            ConflictRepository conflictRepository,
            ConflictSnapshotService conflictSnapshotService,
            ConflictDetectionMapper conflictDetectionMapper,
            ConflictStateStore stateStore,
            ConflictDomainAdapter domainAdapter,
            LiveSeparationEvaluator separationEvaluator,
            PairPersistencePolicy persistencePolicy,
            PairConflictResolutionHandler resolutionHandler,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider,
            Clock clock) {
        this.conflictRepository = conflictRepository;
        this.conflictSnapshotService = conflictSnapshotService;
        this.conflictDetectionMapper = conflictDetectionMapper;
        this.stateStore = stateStore;
        this.domainAdapter = domainAdapter;
        this.separationEvaluator = separationEvaluator;
        this.persistencePolicy = persistencePolicy;
        this.resolutionHandler = resolutionHandler;
        this.transactionTemplateProvider = transactionTemplateProvider;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public int recordPersistenceSample(
            String pairKey, String flight1Id, TelemetrySample tel1,
            String flight2Id, TelemetrySample tel2, String triggerFlightId,
            boolean hit, SeparationThresholds thresholds) {
        if (pairKey == null || (!hit && stateStore.getPairPersistence(pairKey) == null)) {
            return hit ? 1 : 0;
        }
        boolean f1First = flight1Id != null && (flight2Id == null || flight1Id.compareTo(flight2Id) <= 0);
        Instant tsA = (f1First ? tel1 : tel2) != null ? (f1First ? tel1 : tel2).timestamp() : null;
        Instant tsB = (f1First ? tel2 : tel1) != null ? (f1First ? tel2 : tel1).timestamp() : null;
        Instant now = clock.instant();
        AtomicInteger hitsHolder = new AtomicInteger();
        stateStore.updatePairPersistence(pairKey, current -> {
            PairPersistencePolicy.PersistenceUpdate update = persistencePolicy.recordSample(
                    current, tsA, tsB, triggerFlightId, hit, now, thresholds);
            hitsHolder.set(update.hits());
            return update.snapshot();
        });
        return hitsHolder.get();
    }

    public PairEvaluationOutcome persistLivePairViolation(
            TelemetryBriefVm incoming, FlightBriefVm currentFlight,
            FlightBriefVm otherFlight, TelemetryBriefVm otherTelemetry,
            String pairKey, int persistenceHits, PairSeparationAssessment assessment,
            SeraPriorityPolicy.Decision sera, ConflictType conflictType,
            String primaryLabel, String secondaryLabel, AcasVerticalPlan acasPlan,
            SeparationThresholds thresholds) {
        return runInTransaction(() -> {
            List<Conflict> active = conflictRepository.findActiveBetweenFlights(
                    incoming.flightId(), otherFlight.id(), ACTIVE_STATUSES);
            if (!active.isEmpty()) {
                return updateActivePairConflicts(
                        active, incoming.flightId(), incoming, otherFlight.id(), otherTelemetry,
                        assessment, sera, persistenceHits, acasPlan);
            }
            if (!assessment.immediateNmac() && stateStore.isInResolutionGraceWindow(pairKey)) {
                return null;
            }
            if (!persistencePolicy.isQualifiedForCreation(
                    stateStore.getPairPersistence(pairKey), persistenceHits,
                    assessment.separationLoss(), assessment.immediateNmac(),
                    assessment.imminentAcasRa(), assessment.cpa(), thresholds)) {
                return null;
            }
            Conflict created = conflictDetectionMapper.toLiveEntity(
                    incoming.flightId(), otherFlight, conflictType, assessment.severity(),
                    otherFlight.departureHubId(), assessment.midLat(), assessment.midLon(), assessment.midAlt(),
                    assessment.distHorizM(), assessment.distVertM(), assessment.timeToConflictSec());
            domainAdapter.applySeraAndDaaMetadata(created, sera, assessment.sumHorizPaddingM(),
                    assessment.sumVertPaddingM(), persistenceHits);
            if (created != null && currentFlight != null && currentFlight.flightNumber() != null
                    && created.getDescription() != null) {
                created.setDescription(created.getDescription().replace(incoming.flightId(), currentFlight.flightNumber()));
            }
            domainAdapter.attachPairConflictMessageMetadata(created, primaryLabel, secondaryLabel,
                    assessment.distHorizM(), assessment.distVertM(), assessment.timeToConflictSec());
            boolean acasTriggered = applyAcasAndNmacOnCreate(created, acasPlan, assessment.immediateNmac());
            created = conflictRepository.save(created);
            recordOrderedSnapshot(created, incoming.flightId(), incoming, otherFlight.id(), otherTelemetry,
                    assessment, true);
            return new PairEvaluationOutcome(
                    created != null ? created.getId() : null, true,
                    separationEvaluator.isAlertableSeverity(assessment.severity()),
                    assessment.immediateNmac(), acasTriggered);
        });
    }

    public PairEvaluationOutcome updateScanActivePair(
            List<Conflict> activeConflicts,
            FlightBriefVm f1, TelemetryBriefVm t1,
            FlightBriefVm f2, TelemetryBriefVm t2,
            PairSeparationAssessment assessment, SeraPriorityPolicy.Decision sera,
            int persistenceHits, AcasVerticalPlan acasPlan) {
        return runInTransaction(() -> updateActivePairConflicts(
                activeConflicts, f1.id(), t1, f2.id(), t2, assessment, sera, persistenceHits, acasPlan));
    }

    public PairEvaluationOutcome createScanPairConflict(
            FlightBriefVm f1, TelemetryBriefVm t1, FlightBriefVm f2, TelemetryBriefVm t2,
            PairSeparationAssessment assessment, SeraPriorityPolicy.Decision sera,
            ConflictType conflictType, String f1Label, String f2Label,
            int persistenceHits, AcasVerticalPlan acasPlan) {
        String hubId = f1.departureHubId() != null ? f1.departureHubId() : f2.departureHubId();
        return runInTransaction(() -> {
            Conflict created = conflictDetectionMapper.toEntity(
                    f1, f2, conflictType, assessment.severity(), hubId,
                    assessment.midLat(), assessment.midLon(), assessment.midAlt(),
                    assessment.distHorizM(), assessment.distVertM(), assessment.timeToConflictSec());
            domainAdapter.applySeraAndDaaMetadata(created, sera, assessment.sumHorizPaddingM(),
                    assessment.sumVertPaddingM(), persistenceHits);
            domainAdapter.attachPairConflictMessageMetadata(created, f1Label, f2Label,
                    assessment.distHorizM(), assessment.distVertM(), assessment.timeToConflictSec());
            boolean acasTriggered = applyAcasAndNmacOnCreate(created, acasPlan, assessment.immediateNmac());
            created = conflictRepository.save(created);
            recordOrderedSnapshot(created, f1.id(), t1, f2.id(), t2, assessment, true);
            return new PairEvaluationOutcome(
                    created != null ? created.getId() : null, true,
                    separationEvaluator.isAlertableSeverity(assessment.severity()),
                    assessment.immediateNmac(), acasTriggered);
        });
    }

    private PairEvaluationOutcome updateActivePairConflicts(
            List<Conflict> activeConflicts, String flightAId, TelemetryBriefVm telA,
            String flightBId, TelemetryBriefVm telB, PairSeparationAssessment assessment,
            SeraPriorityPolicy.Decision sera, int persistenceHits, AcasVerticalPlan acasPlan) {
        String primaryConflictId = activeConflicts.getFirst().getId();
        boolean alertEsc = false;
        boolean nmacEsc = false;
        boolean acasTrig = false;
        for (Conflict existing : activeConflicts) {
            ConflictSeverity prevPeak = existing.getMaxSeverity() != null ? existing.getMaxSeverity() : existing.getSeverity();
            boolean crossedHigh = separationEvaluator.isAlertableSeverity(assessment.severity())
                    && (prevPeak == null || !separationEvaluator.isAlertableSeverity(prevPeak));
            boolean crossedCritical = separationEvaluator.isCriticalOrEmergency(assessment.severity())
                    && (prevPeak == null || !separationEvaluator.isCriticalOrEmergency(prevPeak));
            if (crossedHigh || crossedCritical) alertEsc = true;
            if (assessment.immediateNmac() && !isNmacAlreadyDelegated(existing)) {
                nmacEsc = true;
                markNmacDelegated(existing);
            }
            conflictDetectionMapper.updateSeparation(existing, assessment.midLat(), assessment.midLon(),
                    assessment.midAlt(), assessment.distHorizM(), assessment.distVertM(),
                    assessment.timeToConflictSec(), assessment.severity());
            domainAdapter.applySeraAndDaaMetadata(existing, sera, assessment.sumHorizPaddingM(),
                    assessment.sumVertPaddingM(), persistenceHits);
            if (acasPlan != null && !resolutionHandler.isAlreadyAcasResolving(existing)) {
                conflictDetectionMapper.markAcasResolving(existing, acasPlan.actions());
                acasTrig = true;
            }
            conflictRepository.save(existing);
            recordOrderedSnapshot(existing, flightAId, telA, flightBId, telB, assessment, false);
        }
        return new PairEvaluationOutcome(primaryConflictId, false, alertEsc, nmacEsc, acasTrig);
    }

    private boolean applyAcasAndNmacOnCreate(Conflict created, AcasVerticalPlan acasPlan, boolean immediateNmac) {
        boolean acasTriggered = false;
        if (created != null && acasPlan != null) {
            conflictDetectionMapper.markAcasResolving(created, acasPlan.actions());
            acasTriggered = true;
        }
        if (created != null && immediateNmac) {
            markNmacDelegated(created);
        }
        return acasTriggered;
    }

    private void recordOrderedSnapshot(
            Conflict conflict, String flightAId, TelemetryBriefVm telA, String flightBId, TelemetryBriefVm telB,
            PairSeparationAssessment a, boolean forceRecord) {
        if (!stateStore.shouldRecordSnapshot(conflict != null ? conflict.getId() : null, a.severity(), forceRecord)) {
            return;
        }
        boolean reversed = conflict != null && conflict.getPrimaryFlightId() != null && flightBId != null
                && conflict.getPrimaryFlightId().equals(flightBId) && !conflict.getPrimaryFlightId().equals(flightAId);
        TelemetryBriefVm pTel = reversed ? telB : telA;
        TelemetryBriefVm sTel = reversed ? telA : telB;
        conflictSnapshotService.recordSnapshot(conflict, pTel.latitude(), pTel.longitude(), pTel.effectiveAltitudeM(),
                sTel.latitude(), sTel.longitude(), sTel.effectiveAltitudeM(), a.distHorizM(), a.distVertM(),
                a.timeToConflictSec(), a.severity());
    }

    private boolean isNmacAlreadyDelegated(Conflict c) {
        Object val = c != null && c.getData() != null ? c.getData().get("nmacDelegated") : null;
        return Boolean.TRUE.equals(val) || "true".equalsIgnoreCase(String.valueOf(val));
    }

    private void markNmacDelegated(Conflict c) {
        Map<String, Object> copy = c.getData() != null ? new LinkedHashMap<>(c.getData()) : new LinkedHashMap<>();
        copy.put("nmacDelegated", true);
        c.setData(copy);
    }

    private <T> T runInTransaction(Supplier<T> supplier) {
        TransactionTemplate tt = transactionTemplateProvider != null ? transactionTemplateProvider.getIfAvailable() : null;
        return tt != null ? tt.execute(status -> supplier.get()) : supplier.get();
    }
}
