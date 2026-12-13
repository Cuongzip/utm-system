package com.utm.contracts.trajectory;

import com.utm.contracts.trajectory.Trajectory4DEngine.ConflictSeverity;
import com.utm.contracts.trajectory.Trajectory4DEngine.EvaluationResult;
import com.utm.contracts.trajectory.Trajectory4DEngine.SeparationThresholds;
import com.utm.contracts.trajectory.Trajectory4DEngine.Trajectory4D;
import com.utm.contracts.trajectory.Trajectory4DEngine.TrajectoryConflict;
import com.utm.contracts.trajectory.Trajectory4DEngine.Waypoint3D;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: Trajectory4DEngine")
class Trajectory4DEngineTest {

    private Trajectory4DEngine engine;
    private Instant baseTime;

    @BeforeEach
    void setUp() {
        engine = new Trajectory4DEngine();
        baseTime = Instant.parse("2026-12-13T12:00:00Z");
    }

    @Test
    @DisplayName("Should detect critical conflict when two 4D paths cross at the same point and time")
    void evaluatePair_intersectingPathsSameTimeAndAltitude_detectsCriticalConflict() {
        Trajectory4D westToEast = Trajectory4D.of(
                "flight-a",
                List.of(
                        new Waypoint3D(10.7700, 106.6900, 80.0),
                        new Waypoint3D(10.7700, 106.7100, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );
        Trajectory4D southToNorth = Trajectory4D.of(
                "flight-b",
                List.of(
                        new Waypoint3D(10.7600, 106.7000, 80.0),
                        new Waypoint3D(10.7800, 106.7000, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );

        Optional<TrajectoryConflict> result = engine.evaluatePair(
                westToEast, southToNorth, SeparationThresholds.DEFAULT);

        assertThat(result).isPresent();
        TrajectoryConflict conflict = result.get();
        assertThat(conflict.otherFlightId()).isEqualTo("flight-b");
        assertThat(conflict.horizontalDistanceM()).isLessThan(10.0);
        assertThat(conflict.verticalDistanceM()).isEqualTo(0.0);
        assertThat(conflict.severity()).isEqualTo(ConflictSeverity.CRITICAL);
        assertThat(conflict.conflictTime()).isBetween(baseTime.plusSeconds(55), baseTime.plusSeconds(65));
        assertThat(conflict.midLat()).isBetween(10.769, 10.771);
        assertThat(conflict.midLon()).isBetween(106.699, 106.701);
        assertThat(conflict.midAltitudeM()).isEqualTo(80.0);
    }

    @Test
    @DisplayName("Should report clear when intersecting paths are temporally separated")
    void evaluatePair_sameRouteDifferentTimeWindow_returnsEmpty() {
        List<Waypoint3D> route = List.of(
                new Waypoint3D(10.7700, 106.6900, 80.0),
                new Waypoint3D(10.7700, 106.7100, 80.0)
        );
        Trajectory4D first = Trajectory4D.of("flight-1", route, baseTime, baseTime.plusSeconds(120));
        Trajectory4D second = Trajectory4D.of("flight-2", route, baseTime.plusSeconds(180), baseTime.plusSeconds(300));

        Optional<TrajectoryConflict> result = engine.evaluatePair(first, second, SeparationThresholds.DEFAULT);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Should report clear when overlapping routes maintain safe vertical separation")
    void evaluatePair_sameHorizontalPathSafeVerticalSeparation_returnsEmpty() {
        Trajectory4D lower = Trajectory4D.of(
                "flight-low",
                List.of(
                        new Waypoint3D(10.7700, 106.6900, 60.0),
                        new Waypoint3D(10.7700, 106.7100, 60.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );
        Trajectory4D upper = Trajectory4D.of(
                "flight-high",
                List.of(
                        new Waypoint3D(10.7700, 106.6900, 100.0),
                        new Waypoint3D(10.7700, 106.7100, 100.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );

        Optional<TrajectoryConflict> result = engine.evaluatePair(lower, upper, SeparationThresholds.DEFAULT);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Should detect conflict when vertical separation breaches minimum threshold")
    void evaluatePair_verticalSeparationBreach_detectsConflict() {
        Trajectory4D lower = Trajectory4D.of(
                "flight-low",
                List.of(
                        new Waypoint3D(10.7700, 106.6900, 80.0),
                        new Waypoint3D(10.7700, 106.7100, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );
        Trajectory4D upper = Trajectory4D.of(
                "flight-upper",
                List.of(
                        new Waypoint3D(10.7700, 106.6900, 100.0),
                        new Waypoint3D(10.7700, 106.7100, 100.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );

        Optional<TrajectoryConflict> result = engine.evaluatePair(lower, upper, SeparationThresholds.DEFAULT);

        assertThat(result).isPresent();
        assertThat(result.get().verticalDistanceM()).isEqualTo(20.0);
        assertThat(result.get().horizontalDistanceM()).isEqualTo(0.0);
        assertThat(result.get().severity()).isEqualTo(ConflictSeverity.MEDIUM);
    }

    @Test
    @DisplayName("Should distinguish horizontal breach from safe parallel offset")
    void evaluatePair_parallelRoutes_detectsBreachOnlyInsideHorizontalThreshold() {
        Trajectory4D baseline = Trajectory4D.of(
                "flight-base",
                List.of(
                        new Waypoint3D(10.7700, 106.6900, 80.0),
                        new Waypoint3D(10.7700, 106.7100, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );
        Trajectory4D breachingParallel = Trajectory4D.of(
                "flight-close",
                List.of(
                        new Waypoint3D(10.7709, 106.6900, 80.0),
                        new Waypoint3D(10.7709, 106.7100, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );
        Trajectory4D safeParallel = Trajectory4D.of(
                "flight-far",
                List.of(
                        new Waypoint3D(10.7725, 106.6900, 80.0),
                        new Waypoint3D(10.7725, 106.7100, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );

        Optional<TrajectoryConflict> breach = engine.evaluatePair(
                baseline, breachingParallel, SeparationThresholds.DEFAULT);
        Optional<TrajectoryConflict> safe = engine.evaluatePair(
                baseline, safeParallel, SeparationThresholds.DEFAULT);

        assertThat(breach).isPresent();
        assertThat(breach.get().horizontalDistanceM()).isBetween(95.0, 105.0);
        assertThat(safe).isEmpty();
    }

    @Test
    @DisplayName("Should ignore self flight ID and report accurate evaluated count against multiple flights")
    void evaluateAgainstMany_mixedCandidates_excludesSelfAndAggregatesConflicts() {
        Trajectory4D candidate = Trajectory4D.of(
                "flight-main",
                List.of(
                        new Waypoint3D(10.7700, 106.6900, 80.0),
                        new Waypoint3D(10.7700, 106.7100, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );
        Trajectory4D crossing = Trajectory4D.of(
                "flight-conflict",
                List.of(
                        new Waypoint3D(10.7600, 106.7000, 82.0),
                        new Waypoint3D(10.7800, 106.7000, 82.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );
        Trajectory4D distant = Trajectory4D.of(
                "flight-clear",
                List.of(
                        new Waypoint3D(10.8500, 106.6900, 80.0),
                        new Waypoint3D(10.8500, 106.7100, 80.0)
                ),
                baseTime,
                baseTime.plusSeconds(120)
        );

        EvaluationResult result = engine.evaluateAgainstMany(
                candidate, List.of(candidate, crossing, distant), SeparationThresholds.DEFAULT);

        assertThat(result.clear()).isFalse();
        assertThat(result.evaluatedTrajectories()).isEqualTo(2);
        assertThat(result.conflicts()).hasSize(1);
        assertThat(result.conflicts().getFirst().otherFlightId()).isEqualTo("flight-conflict");
    }
}
