package com.utm.starter.benchmark;

import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.EnergyMath.WindGroundSpeed;
import com.utm.starter.math.GeoMath;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class MathHotPathJmhBenchmark {

    private static final int BATCH = 1000;

    private double[] lat1;
    private double[] lon1;
    private double[] lat2;
    private double[] lon2;
    private double[] airspeed;
    private double[] trackDeg;
    private double[] windSpeed;
    private double[] windFromDeg;
    private double[] distanceM;

    @Setup(Level.Trial)
    public void setUp() {
        Random rng = new Random(42L);
        lat1 = new double[BATCH];
        lon1 = new double[BATCH];
        lat2 = new double[BATCH];
        lon2 = new double[BATCH];
        airspeed = new double[BATCH];
        trackDeg = new double[BATCH];
        windSpeed = new double[BATCH];
        windFromDeg = new double[BATCH];
        distanceM = new double[BATCH];
        for (int i = 0; i < BATCH; i++) {
            lat1[i] = 10.6 + rng.nextDouble() * 0.4;
            lon1[i] = 106.5 + rng.nextDouble() * 0.4;
            lat2[i] = lat1[i] + (rng.nextDouble() - 0.5) * 0.05;
            lon2[i] = lon1[i] + (rng.nextDouble() - 0.5) * 0.05;
            airspeed[i] = 12.0 + rng.nextDouble() * 12.0;
            trackDeg[i] = rng.nextDouble() * 360.0;
            windSpeed[i] = rng.nextDouble() * 8.0;
            windFromDeg[i] = rng.nextDouble() * 360.0;
            distanceM[i] = 100.0 + rng.nextDouble() * 3000.0;
        }
    }

    @Benchmark
    public void haversineMeters1000(Blackhole bh) {
        double sum = 0.0;
        for (int i = 0; i < BATCH; i++) {
            sum += GeoMath.haversineMeters(lat1[i], lon1[i], lat2[i], lon2[i]);
        }
        bh.consume(sum);
    }

    @Benchmark
    public void energyWindAndCruiseWh1000(Blackhole bh) {
        double sum = 0.0;
        for (int i = 0; i < BATCH; i++) {
            WindGroundSpeed wg = EnergyMath.computeWindGroundSpeed(
                    airspeed[i], trackDeg[i], windSpeed[i], windFromDeg[i]);
            if (wg.flyable()) {
                sum += EnergyMath.cruiseEnergyWh(distanceM[i], wg.groundSpeedMs(), 220.0, 1.15, 1.0);
            }
        }
        bh.consume(sum);
    }
}
