package com.utm.contracts.trajectory;

import com.utm.contracts.trajectory.Trajectory4DEngine.EvaluationResult;
import com.utm.contracts.trajectory.Trajectory4DEngine.SeparationThresholds;
import com.utm.contracts.trajectory.Trajectory4DEngine.Trajectory4D;
import com.utm.contracts.trajectory.Trajectory4DEngine.Waypoint3D;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class Trajectory4DJmhBenchmark {

    private static final Instant BASE_TIME = Instant.parse("2026-12-16T08:00:00Z");

    @State(Scope.Benchmark)
    public static class OverlapState {
        @Param({"100", "500", "1000"})
        public int peerCount;

        public Trajectory4DEngine engine;
        public Trajectory4D candidate;
        public List<Trajectory4D> peers;

        @Setup(Level.Trial)
        public void setUp() {
            engine = new Trajectory4DEngine();
            Random rng = new Random(42L + peerCount);
            candidate = buildTrajectory(rng, "cand", 10.77, 106.70, 20, 0, 600);
            peers = new ArrayList<>(peerCount);
            for (int i = 0; i < peerCount; i++) {
                boolean overlaps = (i % 100) < 15;
                int offsetSec = overlaps ? rng.nextInt(500) : 1200 + rng.nextInt(14_400);
                double lat = 10.77 + (rng.nextDouble() - 0.5) * 0.04;
                double lon = 106.70 + (rng.nextDouble() - 0.5) * 0.04;
                peers.add(buildTrajectory(rng, "peer-" + i, lat, lon, 20, offsetSec, 600));
            }
        }
    }

    @State(Scope.Benchmark)
    public static class SameHourDisjointState {
        public Trajectory4DEngine engine;
        public Trajectory4D candidate;
        public List<Trajectory4D> peers;

        @Setup(Level.Trial)
        public void setUp() {
            engine = new Trajectory4DEngine();
            Random rng = new Random(4200L);
            candidate = buildTrajectory(rng, "cand-disjoint", 10.77, 106.70, 20, 0, 900);
            peers = new ArrayList<>(500);
            for (int i = 0; i < 500; i++) {
                boolean near = (i % 10) == 0;
                double latShift = near ? (rng.nextDouble() - 0.5) * 0.02 : 0.15 + (i % 20) * 0.03;
                double lonShift = near ? (rng.nextDouble() - 0.5) * 0.02 : 0.15 + (i / 20) * 0.03;
                peers.add(buildTrajectory(rng, "dj-" + i, 10.77 + latShift, 106.70 + lonShift, 20, 0, 900));
            }
        }
    }

    @Benchmark
    public void evaluateAgainstManyOverlap(OverlapState state, Blackhole bh) {
        EvaluationResult res = state.engine.evaluateAgainstMany(
                state.candidate, state.peers, SeparationThresholds.DEFAULT);
        bh.consume(res);
    }

    @Benchmark
    public void evaluateAgainstManySameHourDisjoint500(SameHourDisjointState state, Blackhole bh) {
        EvaluationResult res = state.engine.evaluateAgainstMany(
                state.candidate, state.peers, SeparationThresholds.DEFAULT);
        bh.consume(res);
    }

    private static Trajectory4D buildTrajectory(
            Random rng, String id, double startLat, double startLon, int waypoints, int offsetSec, int durationSec) {
        List<Waypoint3D> pts = new ArrayList<>(waypoints);
        double lat = startLat;
        double lon = startLon;
        for (int w = 0; w < waypoints; w++) {
            lat += 0.0008 + (rng.nextDouble() - 0.5) * 0.0003;
            lon += (rng.nextDouble() - 0.5) * 0.0008;
            pts.add(new Waypoint3D(lat, lon, 50.0 + (w % 4) * 10.0));
        }
        Instant start = BASE_TIME.plusSeconds(offsetSec);
        return Trajectory4D.of(id, pts, start, start.plusSeconds(durationSec));
    }
}
