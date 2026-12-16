package com.utm.safety.benchmark;

import com.utm.safety.foresight.domain.CandidateDeltaEvaluator;
import com.utm.safety.foresight.domain.DynamicUncertaintyModel;
import com.utm.safety.foresight.domain.LocalAStarPathfinder;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.CompiledSnapshot;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.PathPoint3D;
import com.utm.safety.foresight.domain.Trajectory4DProjector;
import com.utm.safety.foresight.domain.Trajectory4DProjector.AutoResolveProjection;
import com.utm.safety.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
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
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class ForesightJmhBenchmark {

    private static final long NOW_MS = 1_797_408_000_000L;

    @State(Scope.Benchmark)
    public static class ProjectState {
        @Param({"50", "100"})
        public int agentCount;

        public Trajectory4DProjector projector;
        public List<AgentState> states;

        @Setup(Level.Trial)
        public void setUp() {
            projector = new Trajectory4DProjector(DynamicUncertaintyModel.defaultModel(), null);
            states = buildAgents(agentCount, 42L + agentCount);
        }
    }

    @State(Scope.Benchmark)
    public static class CacheAndAStarState {
        public CandidateDeltaEvaluator evaluator;
        public Trajectory4DProjector projector;
        public List<AgentState> states100;
        public BaselineTrajectoryCache cache;
        public AgentState updatedAgentA;
        public AgentState updatedAgentB;
        public boolean toggle;
        public LocalAStarPathfinder pathfinder;
        public LocalEd269AirspaceEvaluator airspaceEvaluator;
        public CompiledSnapshot nfz50Snapshot;
        public List<PathPoint3D> bypassPath;
        public ZonedDateTime evalTime;
        public List<RestrictedZone> nfz50;
        public GeoPoint cpa;

        @Setup(Level.Trial)
        public void setUp() {
            DynamicUncertaintyModel model = DynamicUncertaintyModel.defaultModel();
            projector = new Trajectory4DProjector(model, null);
            evaluator = new CandidateDeltaEvaluator(model, projector);
            states100 = buildAgents(100, 4200L);
            cache = evaluator.buildBaselineTrajectoryCache(states100, 600, 5, List.of());
            ForesightAgent orig = states100.get(50).object();
            updatedAgentA = new AgentState(
                    new ForesightAgent(orig.id(), orig.kind(), orig.label(),
                            orig.lat() + 0.002, orig.lon() - 0.002, orig.altitudeM() + 20.0,
                            (orig.headingDeg() + 25.0) % 360.0, orig.speedMps(), 0.0),
                    orig.altitudeM() + 20.0, 0, (orig.headingDeg() + 25.0) % 360.0, orig.speedMps(),
                    states100.get(50).remainingWaypoints());
            updatedAgentB = states100.get(50);

            pathfinder = new LocalAStarPathfinder();
            nfz50 = new ArrayList<>(50);
            Random rng = new Random(77L);
            for (int i = 0; i < 50; i++) {
                double cLat = 10.768 + (i % 10) * 0.003 + rng.nextDouble() * 0.0005;
                double cLon = 106.698 + (i / 10) * 0.004 + rng.nextDouble() * 0.0005;
                double h = 0.0005;
                nfz50.add(new RestrictedZone("nfz-" + i, "NO_FLY_ZONE", 0.0, 200.0, "ACTIVE", List.of(List.of(
                        List.of(cLon - h, cLat - h), List.of(cLon + h, cLat - h),
                        List.of(cLon + h, cLat + h), List.of(cLon - h, cLat + h),
                        List.of(cLon - h, cLat - h)))));
            }
            cpa = new GeoPoint(10.780, 106.706);
            airspaceEvaluator = new LocalEd269AirspaceEvaluator();
            nfz50Snapshot = airspaceEvaluator.compile(nfz50);
            bypassPath = List.of(
                    new PathPoint3D(10.767, 106.697, 60.0),
                    new PathPoint3D(10.779, 106.704, 60.0),
                    new PathPoint3D(10.793, 106.715, 60.0));
            evalTime = Instant.ofEpochMilli(NOW_MS).atZone(ZoneOffset.UTC);
        }
    }

    @Benchmark
    public void projectTrajectory4D(ProjectState state, Blackhole bh) {
        bh.consume(state.projector.project(state.states, 600, 10, false, false, false, List.of(), NOW_MS));
    }

    @Benchmark
    public void buildBaselineTrajectoryCache100(CacheAndAStarState state, Blackhole bh) {
        bh.consume(state.evaluator.buildBaselineTrajectoryCache(state.states100, 600, 5, List.of()));
    }

    @Benchmark
    public void updateBaselineTrajectoryCacheAgent100(CacheAndAStarState state, Blackhole bh) {
        state.toggle = !state.toggle;
        state.cache.updateAgent(50, state.toggle ? state.updatedAgentA : state.updatedAgentB);
        bh.consume(state.cache.sortedIdx[0]);
    }

    @Benchmark
    public void localAStarPathfinder50Nfz(CacheAndAStarState state, Blackhole bh) {
        bh.consume(state.pathfinder.findBypassPath(10.767, 106.697, 10.793, 106.715, 60.0, state.cpa, 300.0, state.nfz50));
    }

    @Benchmark
    public void autoResolveProjectionAndBaseline100(CacheAndAStarState state, Blackhole bh) {
        AutoResolveProjection proj = state.projector.projectForAutoResolve(
                state.states100, 600, 10, true, List.of(), NOW_MS);
        bh.consume(state.evaluator.buildBaselineFromProjection(
                state.states100, 600, 5, List.of(), proj.kinematics()));
    }

    @Benchmark
    public void localEd269CheckPath50Nfz(CacheAndAStarState state, Blackhole bh) {
        bh.consume(state.airspaceEvaluator.evaluatePath(
                state.nfz50Snapshot, state.bypassPath, null, null, state.evalTime, true));
    }

    private static List<AgentState> buildAgents(int count, long seed) {
        Random rng = new Random(seed);
        List<AgentState> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double lat = 10.74 + rng.nextDouble() * 0.08;
            double lon = 106.66 + rng.nextDouble() * 0.08;
            double alt = 40.0 + (i % 5) * 15.0;
            double hdg = rng.nextDouble() * 360.0;
            double spd = 10.0 + rng.nextDouble() * 8.0;
            ForesightAgent obj = new ForesightAgent("uav-" + i, "uav", "UAV-" + i, lat, lon, alt, hdg, spd, 0.0);
            List<GeoPoint> wps = List.of(
                    new GeoPoint(lat + Math.cos(Math.toRadians(hdg)) * 0.02, lon + Math.sin(Math.toRadians(hdg)) * 0.02),
                    new GeoPoint(lat + Math.cos(Math.toRadians(hdg)) * 0.05, lon + Math.sin(Math.toRadians(hdg)) * 0.05));
            list.add(new AgentState(obj, alt, 0, hdg, spd, wps));
        }
        return list;
    }
}
