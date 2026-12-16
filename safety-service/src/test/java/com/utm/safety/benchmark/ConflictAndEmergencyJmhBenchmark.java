package com.utm.safety.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.safety.conflict.domain.model.PairSeparationAssessment;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.safety.conflict.domain.policy.ConflictSpatialPairIndex;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.AdsbAircraftPoint;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.MutableBatteryRing;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import com.utm.safety.emergency.domain.policy.TelemetryAnomalyDetector;
import com.utm.starter.config.CommonJacksonConfig;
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
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class ConflictAndEmergencyJmhBenchmark {

    private static final Instant BASE_TIME = Instant.parse("2026-12-16T08:00:00Z");

    @State(Scope.Benchmark)
    public static class FleetState {
        @Param({"50", "100", "250"})
        public int flightCount;

        public LiveSeparationEvaluator evaluator;
        public SeparationThresholds thresholds;
        public TelemetrySample[] samples;

        @Setup(Level.Trial)
        public void setUp() {
            evaluator = new LiveSeparationEvaluator(new Trajectory4DEngine(), new SeraPriorityPolicy());
            thresholds = SeparationThresholds.defaults();
            samples = new TelemetrySample[flightCount];
            Random rng = new Random(42L + flightCount);
            for (int i = 0; i < flightCount; i++) {
                samples[i] = new TelemetrySample(
                        "f-" + i, "d-" + i,
                        10.70 + (i % 16) * 0.004 + rng.nextDouble() * 0.001,
                        106.60 + (i / 16) * 0.004 + rng.nextDouble() * 0.001,
                        40.0 + (i % 6) * 15.0,
                        10.0 + rng.nextDouble() * 10.0,
                        rng.nextDouble() * 360.0,
                        (rng.nextDouble() - 0.5) * 2.0,
                        "AUTONOMOUS", 3.0, 5.0, false, BASE_TIME);
            }
        }
    }

    @State(Scope.Benchmark)
    public static class EmergencyState {
        public TelemetryAnomalyDetector detector;
        public ObjectMapper mapper;
        public com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample sample;
        public SensorPersistenceSnapshot persistence;
        public BatteryWindowSnapshot batteryWindow;
        public MutableBatteryRing batteryRing;
        public Map<Long, List<AdsbAircraftPoint>> adsbGrid;

        @Setup(Level.Trial)
        public void setUp() {
            detector = new TelemetryAnomalyDetector();
            mapper = CommonJacksonConfig.SHARED_MAPPER;
            persistence = SensorPersistenceSnapshot.empty();
            BatteryWindowSnapshot win = BatteryWindowSnapshot.empty();
            for (int sec = 0; sec < 60; sec++) {
                var s = new com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample(
                        "d-1", "f-1", 10.77, 106.70, 60.0, 60.0, 88.0 - sec * 0.02, 82.0, 1.0, 14, 0.0,
                        "AUTONOMOUS", BASE_TIME.plusSeconds(sec));
                win = detector.evaluateBatteryDischarge(s, false, win).updatedWindow();
            }
            batteryWindow = win;
            batteryRing = MutableBatteryRing.fromSnapshot(win);
            sample = new com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample(
                    "d-1", "f-1", 10.77, 106.70, 60.0, 60.0, 86.5, 82.0, 1.0, 14, 0.0,
                    "AUTONOMOUS", BASE_TIME.plusSeconds(61));
            Random rng = new Random(99L);
            List<AdsbAircraftPoint> aircraft = new ArrayList<>(100);
            for (int i = 0; i < 100; i++) {
                aircraft.add(new AdsbAircraftPoint(
                        "H" + i, "CS" + i,
                        10.72 + rng.nextDouble() * 0.10,
                        106.65 + rng.nextDouble() * 0.10,
                        100.0 + rng.nextDouble() * 400.0,
                        false));
            }
            adsbGrid = detector.buildAdsbSpatialGrid(aircraft);
        }
    }

    @Benchmark
    public void liveSeparationAllPairs(FleetState state, Blackhole bh) {
        TelemetrySample[] arr = state.samples;
        int breaches = 0;
        for (int i = 0; i < arr.length; i++) {
            for (int j = i + 1; j < arr.length; j++) {
                PairSeparationAssessment res = state.evaluator.assessPair(arr[i], arr[j], state.thresholds);
                if (res.separationLoss() || res.imminentAcasRa()) {
                    breaches++;
                }
            }
        }
        bh.consume(breaches);
    }

    @Benchmark
    public void liveSeparationSpatialIndexed(FleetState state, Blackhole bh) {
        TelemetrySample[] arr = state.samples;
        int n = arr.length;
        double[] lats = new double[n];
        double[] lons = new double[n];
        for (int i = 0; i < n; i++) {
            lats[i] = arr[i].latitude();
            lons[i] = arr[i].longitude();
        }
        double maxRangeM = ConflictSpatialPairIndex.maxPairRangeMeters(state.thresholds);
        int[] breaches = new int[1];
        ConflictSpatialPairIndex.forEachCandidatePair(
                lats, lons, null, n, maxRangeM, state.evaluator, (i, j) -> {
                    PairSeparationAssessment res = state.evaluator.assessPair(arr[i], arr[j], state.thresholds);
                    if (res.separationLoss() || res.imminentAcasRa()) {
                        breaches[0]++;
                    }
                });
        bh.consume(breaches[0]);
    }

    @Benchmark
    public void telemetryAnomalyDetectorSinglePacket(EmergencyState state, Blackhole bh) {
        bh.consume(state.detector.evaluateSensorThresholds(state.sample, "AUTONOMOUS", false, state.persistence));
        bh.consume(state.detector.evaluateBatteryDischarge(state.sample, false, state.batteryWindow));
        bh.consume(state.detector.evaluateAdsbProximity(state.sample, state.adsbGrid));
    }

    @Benchmark
    public void telemetryAnomalyDetectorSinglePacketInPlace(EmergencyState state, Blackhole bh) {
        bh.consume(state.detector.evaluateSensorThresholds(state.sample, "AUTONOMOUS", false, state.persistence));
        bh.consume(state.detector.evaluateBatteryDischargeInPlace(state.sample, false, state.batteryRing));
        bh.consume(state.detector.evaluateAdsbProximity(state.sample, state.adsbGrid));
    }

    @Benchmark
    public void batteryWindowSnapshotJacksonRoundTrip(EmergencyState state, Blackhole bh) throws Exception {
        String json = state.mapper.writeValueAsString(state.batteryWindow);
        BatteryWindowSnapshot restored = state.mapper.readValue(json, BatteryWindowSnapshot.class);
        bh.consume(restored);
    }
}
