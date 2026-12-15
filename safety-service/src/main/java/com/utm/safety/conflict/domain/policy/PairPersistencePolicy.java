package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.CpaResult;
import com.utm.safety.conflict.domain.model.SeparationThresholds;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class PairPersistencePolicy {

    private static final long MIN_PERSISTENCE_EPOCH_STEP_MS = 500L;

    public record PersistenceSample(Instant sampleEpoch, Instant recordedAt, boolean hit) {
    }

    public record PersistenceWindowSnapshot(
            List<PersistenceSample> samples,
            Instant lastSampleTsA,
            Instant lastSampleTsB,
            String lastTriggerFlightId,
            Instant lastSampleEpoch,
            Instant lastWallUpdatedAt
    ) {
        public PersistenceWindowSnapshot {
            samples = samples == null ? List.of() : List.copyOf(samples);
        }

        public static PersistenceWindowSnapshot empty() {
            return new PersistenceWindowSnapshot(List.of(), null, null, null, null, null);
        }
    }

    public record PersistenceUpdate(PersistenceWindowSnapshot snapshot, int hits) {
    }

    public PersistenceUpdate recordSample(
            PersistenceWindowSnapshot current,
            Instant tsA,
            Instant tsB,
            String triggerFlightId,
            boolean hit,
            Instant now,
            SeparationThresholds thresholds) {
        PersistenceWindowSnapshot base = current != null ? current : PersistenceWindowSnapshot.empty();
        Instant sampleEpoch = resolveSampleEpoch(tsA, tsB, now);
        int windowN = Math.max(1, thresholds.daaPersistenceN());
        Instant sampleCutoff = sampleEpoch.minusMillis(
                (long) (Math.max(thresholds.daaPersistenceTimeSec() * 2.0, 15.0) * 1000.0));

        Deque<PersistenceSample> deque = new ArrayDeque<>(base.samples());
        while (!deque.isEmpty() && deque.peekFirst().sampleEpoch().isBefore(sampleCutoff)) {
            deque.removeFirst();
        }

        Instant nextLastTsA = base.lastSampleTsA();
        Instant nextLastTsB = base.lastSampleTsB();
        String nextLastTrigger = base.lastTriggerFlightId();
        Instant nextLastEpoch = base.lastSampleEpoch();
        Instant nextLastWall = base.lastWallUpdatedAt();

        boolean shouldCommit;
        if (deque.isEmpty()) {
            shouldCommit = true;
        } else if (tsA != null || tsB != null) {
            boolean aAdvanced = tsA != null && !tsA.equals(base.lastSampleTsA());
            boolean bAdvanced = tsB != null && !tsB.equals(base.lastSampleTsB());
            boolean bothAdvanced = aAdvanced && bAdvanced;
            long epochStepMs = base.lastSampleEpoch() != null
                    ? Math.abs(Duration.between(base.lastSampleEpoch(), sampleEpoch).toMillis())
                    : MIN_PERSISTENCE_EPOCH_STEP_MS;
            shouldCommit = bothAdvanced
                    || ((aAdvanced || bAdvanced) && epochStepMs >= MIN_PERSISTENCE_EPOCH_STEP_MS);
        } else {
            long wallStepMs = base.lastWallUpdatedAt() != null
                    ? Duration.between(base.lastWallUpdatedAt(), now).toMillis()
                    : MIN_PERSISTENCE_EPOCH_STEP_MS;
            boolean oppositeFlightPingPong = triggerFlightId != null
                    && base.lastTriggerFlightId() != null
                    && !triggerFlightId.equals(base.lastTriggerFlightId());
            shouldCommit = !oppositeFlightPingPong || wallStepMs >= MIN_PERSISTENCE_EPOCH_STEP_MS;
        }

        if (shouldCommit) {
            deque.addLast(new PersistenceSample(sampleEpoch, now, hit));
            while (deque.size() > windowN) {
                deque.removeFirst();
            }
            nextLastTsA = tsA;
            nextLastTsB = tsB;
            nextLastTrigger = triggerFlightId;
            nextLastEpoch = sampleEpoch;
            nextLastWall = now;
        } else if (hit && !deque.peekLast().hit()) {
            deque.removeLast();
            deque.addLast(new PersistenceSample(sampleEpoch, now, true));
            nextLastWall = now;
        }

        int hits = 0;
        for (PersistenceSample sample : deque) {
            if (sample.hit()) {
                hits++;
            }
        }
        PersistenceWindowSnapshot updated = new PersistenceWindowSnapshot(
                new ArrayList<>(deque),
                nextLastTsA,
                nextLastTsB,
                nextLastTrigger,
                nextLastEpoch,
                nextLastWall);
        return new PersistenceUpdate(updated, hits);
    }

    public boolean isQualifiedForCreation(
            PersistenceWindowSnapshot state,
            int persistenceHits,
            boolean isSeparationLoss,
            boolean immediateNmac,
            boolean imminentAcasRa,
            CpaResult cpa,
            SeparationThresholds thresholds) {
        double urgencySec = cpa == null
                ? 0.0
                : (cpa.wellClearBreachPredicted()
                        ? Math.min(cpa.tcpa(), cpa.wellClearEntrySec())
                        : cpa.tcpa());
        if (immediateNmac || imminentAcasRa || isSeparationLoss || urgencySec <= 45.0) {
            return true;
        }
        if (persistenceHits >= Math.max(1, thresholds.daaPersistenceM())) {
            return true;
        }
        if (state == null || state.samples().isEmpty()) {
            return false;
        }
        Instant firstHit = null;
        Instant lastHit = null;
        for (PersistenceSample sample : state.samples()) {
            if (sample.hit()) {
                if (firstHit == null) {
                    firstHit = sample.sampleEpoch();
                }
                lastHit = sample.sampleEpoch();
            }
        }
        if (firstHit != null && lastHit != null) {
            double spanSec = Math.abs(Duration.between(firstHit, lastHit).toMillis()) / 1000.0;
            return spanSec >= thresholds.daaPersistenceTimeSec();
        }
        return false;
    }

    public boolean isWithinHysteresisHold(
            Instant detectedAt,
            Instant pairLastConflictAt,
            Instant now,
            double hysteresisTimeSec) {
        if (hysteresisTimeSec <= 0.0) {
            return false;
        }
        long holdMillis = (long) (hysteresisTimeSec * 1000.0);
        if (detectedAt != null && detectedAt.plusMillis(holdMillis).isAfter(now)) {
            return true;
        }
        return pairLastConflictAt != null && pairLastConflictAt.plusMillis(holdMillis).isAfter(now);
    }

    private static Instant resolveSampleEpoch(Instant tsA, Instant tsB, Instant fallbackNow) {
        if (tsA != null && tsB != null) {
            return tsA.isAfter(tsB) ? tsA : tsB;
        }
        if (tsA != null) {
            return tsA;
        }
        if (tsB != null) {
            return tsB;
        }
        return fallbackNow;
    }
}
