package com.utm.externalais.ai;

import com.utm.externalais.ai.domain.BriefingDomainModels.AirspacePathCheck;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingEvaluation;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingPoint;
import com.utm.externalais.ai.domain.BriefingDomainModels.NotamNotice;
import com.utm.externalais.ai.domain.BriefingDomainModels.TrafficContact;
import com.utm.externalais.ai.domain.BriefingDomainModels.WeatherSnapshot;
import com.utm.externalais.ai.domain.BriefingRiskEvaluator;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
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
public class BriefingRiskJmhBenchmark {

    private BriefingRiskEvaluator evaluator;
    private List<BriefingPoint> route;
    private List<TrafficContact> traffic;
    private List<NotamNotice> notams;
    private List<TrafficContact> regionalTraffic;
    private List<NotamNotice> regionalNotams;
    private WeatherSnapshot weather;
    private AirspacePathCheck airspace;

    @Setup(Level.Trial)
    public void setUp() {
        evaluator = new BriefingRiskEvaluator();
        Random rng = new Random(42L);
        route = new ArrayList<>(20);
        for (int i = 0; i < 20; i++) {
            route.add(new BriefingPoint(10.75 + i * 0.004, 106.68 + (i % 3) * 0.003, 80.0));
        }
        traffic = new ArrayList<>(100);
        for (int i = 0; i < 100; i++) {
            traffic.add(new TrafficContact(
                    "HEX" + i, "CS" + i,
                    10.70 + rng.nextDouble() * 0.25,
                    106.60 + rng.nextDouble() * 0.25,
                    rng.nextDouble() * 6000.0,
                    i % 12 == 0));
        }
        String[] sigs = {"info", "warning", "critical"};
        notams = new ArrayList<>(50);
        for (int i = 0; i < 50; i++) {
            notams.add(new NotamNotice(
                    "N" + i, "Subj", sigs[i % 3], "W", "Text", "2026-12-17T00:00:00Z", false,
                    rng.nextInt(2500),
                    10.68 + rng.nextDouble() * 0.30,
                    106.58 + rng.nextDouble() * 0.30,
                    0.5 + rng.nextDouble() * 2.5));
        }
        regionalTraffic = new ArrayList<>(100);
        for (int i = 0; i < 100; i++) {
            double lat = (i < 5) ? 10.75 + rng.nextDouble() * 0.08 : 9.80 + rng.nextDouble() * 2.0;
            double lon = (i < 5) ? 106.66 + rng.nextDouble() * 0.05 : 105.70 + rng.nextDouble() * 2.0;
            regionalTraffic.add(new TrafficContact("RHEX" + i, "RCS" + i, lat, lon, rng.nextDouble() * 4500.0, i % 15 == 0));
        }
        regionalNotams = new ArrayList<>(50);
        for (int i = 0; i < 50; i++) {
            double lat = (i < 3) ? 10.76 + rng.nextDouble() * 0.06 : 9.50 + rng.nextDouble() * 2.5;
            double lon = (i < 3) ? 106.67 + rng.nextDouble() * 0.04 : 105.50 + rng.nextDouble() * 2.5;
            regionalNotams.add(new NotamNotice(
                    "RN" + i, "Subj", sigs[i % 3], "W", "Text", "2026-12-17T00:00:00Z", false,
                    rng.nextInt(1500), lat, lon, 0.5 + rng.nextDouble() * 2.0));
        }
        weather = new WeatherSnapshot("GO", "VFR", 5.0, "VVTS", List.of());
        airspace = new AirspacePathCheck(true, List.of());
    }

    @Benchmark
    public void evaluate20x100x50(Blackhole bh) {
        BriefingEvaluation res = evaluator.evaluate(route, 80.0, weather, airspace, traffic, notams);
        bh.consume(res);
    }

    @Benchmark
    public void evaluate20x100x50Regional(Blackhole bh) {
        BriefingEvaluation res = evaluator.evaluate(route, 80.0, weather, airspace, regionalTraffic, regionalNotams);
        bh.consume(res);
    }
}
