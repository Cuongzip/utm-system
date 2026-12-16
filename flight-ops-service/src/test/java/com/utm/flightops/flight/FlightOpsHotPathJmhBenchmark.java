package com.utm.flightops.flight;

import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.HubProfile;
import com.utm.flightops.fleet.domain.model.MissionScoringRequest;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import com.utm.flightops.flight.domain.engine.FlightEnergyCalculator;
import com.utm.flightops.flight.domain.engine.RouteGeometryCompiler;
import com.utm.flightops.flight.domain.engine.SoraAssessmentEngine;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.FlightDomainModels.DroneEnergyProfile;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationInput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraInput;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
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

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class FlightOpsHotPathJmhBenchmark {

    @State(Scope.Benchmark)
    public static class RouteAndPolicyState {
        public RouteGeometryCompiler compiler;
        public List<List<Double>> coords100;
        public CompiledRoute compiled100;
        public double hitLat;
        public double hitLon;
        public double hitAlt;
        public SoraAssessmentEngine sora;
        public SoraInput soraInput;
        public FlightEnergyCalculator energy;
        public EnergyEvaluationInput energyInput20;

        @Setup(Level.Trial)
        public void setUp() {
            compiler = new RouteGeometryCompiler();
            coords100 = new ArrayList<>(100);
            double lat = 10.70, lon = 106.65;
            for (int i = 0; i < 100; i++) {
                lat += 0.001;
                lon += (i % 2 == 0 ? 1 : -1) * 0.0004;
                coords100.add(List.of(lon, lat, 50.0 + (i % 5) * 10.0));
            }
            compiled100 = compiler.compileRoute(coords100, 60.0);
            List<Double> mid = coords100.get(50);
            hitLon = mid.get(0) + 0.00003;
            hitLat = mid.get(1) + 0.00003;
            hitAlt = mid.get(2) + 1.5;

            sora = new SoraAssessmentEngine();
            soraInput = new SoraInput(
                    PopulationDensityClass.SUBURBAN_UNDER_500, 2, AirspaceEncounterCategory.AEC_9, 1,
                    0.0, 80.0, 80.0, null, VisualLineOfSightMode.BVLOS,
                    false, FlightType.DELIVERY, 2.5, 600.0, 12.0, 22.0, null);

            energy = new FlightEnergyCalculator();
            DroneEnergyProfile drone = new DroneEnergyProfile(550.0, 260.0, 210.0, 15.0, 100.0, 12.0, 5.0, 30.0, 92.0);
            List<List<Double>> route20 = new ArrayList<>(20);
            for (int i = 0; i < 20; i++) {
                route20.add(List.of(106.68 + i * 0.0015, 10.76 + (i % 3) * 0.0008, 40.0 + (i % 4) * 15.0));
            }
            energyInput20 = new EnergyEvaluationInput(drone, 4200.0, 90.0, 1.8, route20, 6.0, 135.0, null);
        }
    }

    @State(Scope.Benchmark)
    public static class DroneFleetState {
        @Param({"100", "500"})
        public int droneCount;

        public UnifiedDroneScoringEngine scoring;
        public List<DroneCandidateProfile> drones;
        public Map<String, HubProfile> hubs;
        public Map<String, Double> batteries;
        public MissionScoringRequest request;
        public ScoringWeights weights;

        @Setup(Level.Trial)
        public void setUp() {
            scoring = new UnifiedDroneScoringEngine();
            weights = ScoringWeights.balancedDefault();
            Random rng = new Random(42L + droneCount);
            hubs = new HashMap<>(32);
            for (int h = 0; h < 20; h++) {
                String hid = "hub-" + h;
                hubs.put(hid, new HubProfile(hid, "Hub " + h, "active",
                        10.72 + (h % 5) * 0.025, 106.65 + (h / 5) * 0.025, 16));
            }
            drones = new ArrayList<>(droneCount);
            batteries = new HashMap<>(droneCount * 2);
            ZonedDateTime maint = ZonedDateTime.of(2027, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
            for (int i = 0; i < droneCount; i++) {
                String id = "drone-" + i;
                String hid = "hub-" + (i % 20);
                drones.add(new DroneCandidateProfile(
                        id, "REG-" + i, i % 10 == 0 ? "maintenance" : "available",
                        hid, hid, 2.0 + rng.nextDouble() * 8.0, 18000.0, 95.0,
                        rng.nextDouble() * 300.0, List.of("Thermal", "LIDAR"), maint));
                batteries.put(id, 45.0 + rng.nextDouble() * 55.0);
            }
            request = new MissionScoringRequest("hub-0", 10.72, 106.65, 4000.0, 360, 1.5, List.of("thermal"));
        }
    }

    @Benchmark
    public void compileRoute100(RouteAndPolicyState state, Blackhole bh) {
        bh.consume(state.compiler.compileRoute(state.coords100, 60.0));
    }

    @Benchmark
    public void crossTrackCursorHit100(RouteAndPolicyState state, Blackhole bh) {
        bh.consume(state.compiler.evaluateCrossTrackError(
                state.compiled100, 50, state.hitLat, state.hitLon, state.hitAlt, 15.0, 10.0));
    }

    @Benchmark
    public void crossTrackCursorMiss100(RouteAndPolicyState state, Blackhole bh) {
        bh.consume(state.compiler.evaluateCrossTrackError(
                state.compiled100, 2, state.hitLat, state.hitLon, state.hitAlt, 15.0, 10.0));
    }

    @Benchmark
    public void soraAssess(RouteAndPolicyState state, Blackhole bh) {
        bh.consume(state.sora.assess(state.soraInput));
    }

    @Benchmark
    public void flightEnergyEvaluate20Wp(RouteAndPolicyState state, Blackhole bh) {
        bh.consume(state.energy.evaluate(state.energyInput20));
    }

    @Benchmark
    public void unifiedDroneScoring(DroneFleetState state, Blackhole bh) {
        bh.consume(state.scoring.scoreCandidates(
                state.drones, state.request, state.weights, state.hubs, state.batteries, 150.0, Set.of()));
    }
}
