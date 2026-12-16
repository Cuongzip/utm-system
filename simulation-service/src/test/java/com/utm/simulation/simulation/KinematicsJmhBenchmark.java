package com.utm.simulation.simulation;

import com.utm.simulation.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.CachedSegment;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.domain.model.TelemetryFrame;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class KinematicsJmhBenchmark {

    @Param({"100", "500"})
    public int uavCount;

    private UavKinematicsEngine engine;
    private EmergencyScenarioInjector injector;
    private SimulationSessionRuntime[] runtimes;

    @Setup(Level.Trial)
    public void setUp() {
        engine = new UavKinematicsEngine();
        injector = new EmergencyScenarioInjector();
        runtimes = new SimulationSessionRuntime[uavCount];
        Random rng = new Random(42L + uavCount);
        for (int i = 0; i < uavCount; i++) {
            double lat = 10.7 + (rng.nextDouble() - 0.5) * 0.2;
            double lon = 106.7 + (rng.nextDouble() - 0.5) * 0.2;
            List<SimulationWaypoint> wps = new ArrayList<>(10);
            for (int w = 0; w < 10; w++) {
                wps.add(new SimulationWaypoint(lat + w * 0.002, lon + (w % 2) * 0.001, 60.0 + (w % 3) * 10.0, 15.0));
            }
            runtimes[i] = new SimulationSessionRuntime(
                    "sess-" + i, "drone-" + i, "flight-" + i, SimulationStatus.RUNNING,
                    15.0, 1.0, 95.0, null, wps, "tok", "h1", "h2", 60.0, "RTH", 1.0, 0L);
            runtimes[i].currentSegment = i % (wps.size() - 1);
            runtimes[i].distanceInSegment = 10.0;
            runtimes[i].currentAlt = 60.0;
        }
    }

    @Benchmark
    public void tickFleet(Blackhole bh) {
        double checksum = 0.0;
        for (int i = 0; i < uavCount; i++) {
            SimulationSessionRuntime rt = runtimes[i];
            if (rt.currentSegment >= rt.cachedSegments.length - 1 || rt.currentBattery < 20.0) {
                rt.currentSegment = 0;
                rt.distanceInSegment = 0.0;
                rt.cumulativeTraveled = 0.0;
                rt.currentBattery = 95.0;
            }
            engine.advance(rt, 1.0);
            CachedSegment seg = rt.cachedSegments[Math.min(rt.currentSegment, rt.cachedSegments.length - 1)];
            double power = engine.computePowerDrawWatts(rt, seg.horizSpeedMps(), seg.vertSpeedMps(), rt.currentAlt);
            rt.currentBattery = engine.consumeNominalBattery(rt.currentBattery, power, 1.0);
            String mode = engine.resolveFlightMode(rt, seg.vertSpeedMps());
            TelemetryFrame frame = engine.synthesizeTelemetryFrame(
                    rt, seg.horizSpeedMps(), seg.vertSpeedMps(), power, 1.0, false, mode, injector);
            checksum += frame.latitude();
        }
        bh.consume(checksum);
    }
}
