package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.FlightCandidate;
import com.utm.safety.conflict.domain.model.PairSeparationAssessment;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.model.StrategicConflictMatch;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: LiveSeparationEvaluator & PairPersistencePolicy (Pure Java Domain)")
class LiveSeparationEvaluatorTest {

    private final SeraPriorityPolicy seraPolicy = new SeraPriorityPolicy();
    private final LiveSeparationEvaluator evaluator = new LiveSeparationEvaluator(new Trajectory4DEngine(), seraPolicy);
    private final PairPersistencePolicy persistencePolicy = new PairPersistencePolicy();

    @Test
    @DisplayName("assessPair detects immediate NMAC and ACAS RA for close head-on telemetry")
    void assessPair_closeHeadOn_flagsImmediateNmacAndCriticalSeverity() {
        TelemetrySample t1 = new TelemetrySample("fl-1", "dr-1", 10.7700, 106.7000, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS", null, null, false, Instant.now());
        TelemetrySample t2 = new TelemetrySample("fl-2", "dr-2", 10.7702, 106.7000, 102.0, 15.0, 180.0, 0.0, "AUTONOMOUS", null, null, false, Instant.now());

        PairSeparationAssessment assessment = evaluator.assessPair(t1, t2, SeparationThresholds.defaults());

        assertThat(assessment.separationLoss()).isTrue();
        assertThat(assessment.immediateNmac()).isTrue();
        assertThat(assessment.imminentAcasRa()).isTrue();
        assertThat(assessment.severity()).isEqualTo(ConflictSeverity.CRITICAL);
        assertThat(assessment.distHorizM()).isLessThan(30.0);
        assertThat(assessment.distVertM()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("evaluateStrategicTrajectories delegates 4D pair intersection to Trajectory4DEngine and arbitrates priority")
    void evaluateStrategicTrajectories_crossingWithHigherPriority_preemptsLowerPriority() {
        ZonedDateTime dep = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneOffset.UTC);
        ZonedDateTime arr = dep.plusMinutes(5);
        FlightCandidate routine = new FlightCandidate(
                "fl-routine", "FL-100", "dr-2", "hub-1", "hub-2", "authorized", 80.0,
                dep.toInstant(), arr.toInstant(),
                List.of(new Trajectory4DEngine.Waypoint3D(10.7700, 106.7000, 80.0),
                        new Trajectory4DEngine.Waypoint3D(10.7700, 106.7100, 80.0)),
                List.of(), 15.0, 10.0, 20, false, dep.minusMinutes(10).toInstant(), "delivery");

        StrategicConflictMatch.StrategicEvaluation eval = evaluator.evaluateStrategicTrajectories(
                List.of(new Trajectory4DEngine.Waypoint3D(10.7650, 106.7050, 80.0),
                        new Trajectory4DEngine.Waypoint3D(10.7750, 106.7050, 80.0)),
                dep, arr, 15.0, "fl-med", 15.0, 10.0, 90, true, dep.toInstant(),
                List.of(routine), SeparationThresholds.defaults());

        assertThat(eval.clear()).isTrue();
        assertThat(eval.evaluatedFlightsCount()).isEqualTo(1);
        assertThat(eval.preemptedFlightIds()).containsExactly("fl-routine");
        assertThat(eval.conflicts()).hasSize(1);
        assertThat(eval.conflicts().getFirst().blocking()).isFalse();
        assertThat(eval.conflicts().getFirst().arbitration()).isEqualTo("PREEMPTS_LOWER_PRIORITY");
    }

    @Test
    @DisplayName("PairPersistencePolicy requires 2-of-4 distinct epochs for long-range predicted conflict and enforces hysteresis")
    void pairPersistencePolicy_requiresDistinctEpochsAndEnforcesHysteresis() {
        SeparationThresholds thresholds = SeparationThresholds.defaults();
        Instant t0 = Instant.parse("2026-12-14T10:00:00Z");

        var first = persistencePolicy.recordSample(null, t0, t0, "fl-1", true, t0, thresholds);
        assertThat(first.hits()).isEqualTo(1);

        var sameEpoch = persistencePolicy.recordSample(first.snapshot(), t0, t0.plusMillis(100), "fl-2", true, t0.plusMillis(100), thresholds);
        assertThat(sameEpoch.hits()).isEqualTo(1);

        var secondEpoch = persistencePolicy.recordSample(sameEpoch.snapshot(), t0.plusSeconds(1), t0.plusMillis(100), "fl-1", true, t0.plusSeconds(1), thresholds);
        assertThat(secondEpoch.hits()).isEqualTo(2);

        assertThat(persistencePolicy.isWithinHysteresisHold(t0, null, t0.plusSeconds(2), 5.0)).isTrue();
        assertThat(persistencePolicy.isWithinHysteresisHold(t0, null, t0.plusSeconds(6), 5.0)).isFalse();
    }
}
