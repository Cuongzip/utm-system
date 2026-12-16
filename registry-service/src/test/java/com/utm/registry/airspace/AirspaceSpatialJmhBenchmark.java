package com.utm.registry.airspace;

import com.utm.registry.airspace.domain.engine.PolygonSpatialEngine;
import com.utm.registry.airspace.domain.engine.SpatialGrid;
import com.utm.registry.airspace.domain.model.FlattenedPolygon;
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
public class AirspaceSpatialJmhBenchmark {

    public record ZoneEntry(int order, FlattenedPolygon polygon) {
    }

    private PolygonSpatialEngine spatial;
    private SpatialGrid<ZoneEntry> localGrid;
    private SpatialGrid<ZoneEntry> mixedGrid;
    private List<ZoneEntry> mixedZones;
    private double[] ptLat;
    private double[] ptLon;
    private double[] segLat1;
    private double[] segLon1;
    private double[] segLat2;
    private double[] segLon2;

    @Setup(Level.Trial)
    public void setUp() {
        spatial = new PolygonSpatialEngine();
        Random rng = new Random(42L);
        List<ZoneEntry> localZones = buildZones(rng, 100, 0);
        mixedZones = buildZones(new Random(42L), 100, 20);
        localGrid = SpatialGrid.build(localZones, z -> z.polygon().bbox(), ZoneEntry::order);
        mixedGrid = SpatialGrid.build(mixedZones, z -> z.polygon().bbox(), ZoneEntry::order);

        ptLat = new double[10];
        ptLon = new double[10];
        for (int i = 0; i < 10; i++) {
            ptLat[i] = 10.3 + rng.nextDouble() * 1.1;
            ptLon[i] = 106.2 + rng.nextDouble() * 1.1;
        }
        segLat1 = new double[20];
        segLon1 = new double[20];
        segLat2 = new double[20];
        segLon2 = new double[20];
        for (int i = 0; i < 20; i++) {
            segLat1[i] = 10.3 + rng.nextDouble() * 1.0;
            segLon1[i] = 106.2 + rng.nextDouble() * 1.0;
            segLat2[i] = segLat1[i] + (rng.nextDouble() - 0.5) * 0.2;
            segLon2[i] = segLon1[i] + (rng.nextDouble() - 0.5) * 0.2;
        }
    }

    @Benchmark
    public void queryPoint10x100Local(Blackhole bh) {
        int hits = 0;
        for (int i = 0; i < ptLat.length; i++) {
            for (ZoneEntry z : localGrid.queryPoint(ptLat[i], ptLon[i], ZoneEntry::order)) {
                if (spatial.isPointInPolygon(ptLat[i], ptLon[i], z.polygon())) {
                    hits++;
                }
            }
        }
        bh.consume(hits);
    }

    @Benchmark
    public void queryPoint10x120WithOverflow(Blackhole bh) {
        int hits = 0;
        for (int i = 0; i < ptLat.length; i++) {
            for (ZoneEntry z : mixedGrid.queryPoint(ptLat[i], ptLon[i], ZoneEntry::order)) {
                if (spatial.isPointInPolygon(ptLat[i], ptLon[i], z.polygon())) {
                    hits++;
                }
            }
        }
        bh.consume(hits);
    }

    @Benchmark
    public void clipSegment20x120(Blackhole bh) {
        int intervals = 0;
        for (int i = 0; i < segLat1.length; i++) {
            double minLat = Math.min(segLat1[i], segLat2[i]);
            double maxLat = Math.max(segLat1[i], segLat2[i]);
            double minLon = Math.min(segLon1[i], segLon2[i]);
            double maxLon = Math.max(segLon1[i], segLon2[i]);
            for (ZoneEntry z : mixedGrid.queryBbox(minLat, maxLat, minLon, maxLon, mixedZones, ZoneEntry::order)) {
                intervals += spatial.clipSegmentToPolygon(
                        segLat1[i], segLon1[i], segLat2[i], segLon2[i], 0.0, 1.0, z.polygon()).size();
            }
        }
        bh.consume(intervals);
    }

    private List<ZoneEntry> buildZones(Random rng, int localCount, int overflowCount) {
        List<ZoneEntry> zones = new ArrayList<>(localCount + overflowCount);
        int order = 0;
        for (int i = 0; i < localCount; i++) {
            double lat = 10.3 + rng.nextDouble() * 1.1;
            double lon = 106.2 + rng.nextDouble() * 1.1;
            double half = 0.008 + rng.nextDouble() * 0.025;
            zones.add(new ZoneEntry(order++, spatial.flattenPolygon(box(lat, lon, half, i % 4 == 0 ? half * 0.4 : 0.0))));
        }
        for (int i = 0; i < overflowCount; i++) {
            double lat = 10.4 + rng.nextDouble() * 0.9;
            double lon = 106.3 + rng.nextDouble() * 0.9;
            double half = 0.32 + rng.nextDouble() * 0.15;
            zones.add(new ZoneEntry(order++, spatial.flattenPolygon(box(lat, lon, half, i % 2 == 0 ? half * 0.35 : 0.0))));
        }
        return zones;
    }

    private static List<List<List<Double>>> box(double cLat, double cLon, double half, double holeHalf) {
        List<List<List<Double>>> rings = new ArrayList<>();
        rings.add(List.of(
                List.of(cLon - half, cLat - half), List.of(cLon + half, cLat - half),
                List.of(cLon + half, cLat + half), List.of(cLon - half, cLat + half),
                List.of(cLon - half, cLat - half)));
        if (holeHalf > 0.0) {
            rings.add(List.of(
                    List.of(cLon - holeHalf, cLat - holeHalf), List.of(cLon + holeHalf, cLat - holeHalf),
                    List.of(cLon + holeHalf, cLat + holeHalf), List.of(cLon - holeHalf, cLat + holeHalf),
                    List.of(cLon - holeHalf, cLat - holeHalf)));
        }
        return rings;
    }
}
