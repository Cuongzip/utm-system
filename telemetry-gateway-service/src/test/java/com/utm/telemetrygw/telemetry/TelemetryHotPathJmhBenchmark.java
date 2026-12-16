package com.utm.telemetrygw.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.domain.model.HeightReferenceType;
import com.utm.telemetrygw.telemetry.domain.model.HorizontalAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.RidOperationalStatus;
import com.utm.telemetrygw.telemetry.domain.model.SpeedAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.VerticalAccuracy;
import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class TelemetryHotPathJmhBenchmark {

    private static final int BATCH = 1000;

    private AstmTelemetryNormalizationPolicy policy;
    private ObjectMapper mapper;
    private double[] heights;
    private double[] speeds;
    private double[] vSpeeds;
    private double[] headings;
    private TelemetryRecordVm sampleVm;

    @Setup(Level.Trial)
    public void setUp() {
        policy = new AstmTelemetryNormalizationPolicy();
        mapper = CommonJacksonConfig.SHARED_MAPPER;
        Random rng = new Random(42L);
        heights = new double[BATCH];
        speeds = new double[BATCH];
        vSpeeds = new double[BATCH];
        headings = new double[BATCH];
        for (int i = 0; i < BATCH; i++) {
            heights[i] = (i % 20 == 0) ? -1000.0 : rng.nextDouble() * 300.0;
            speeds[i] = (i % 25 == 0) ? 255.0 : rng.nextDouble() * 40.0;
            vSpeeds[i] = (i % 30 == 0) ? 63.0 : (rng.nextDouble() - 0.5) * 16.0;
            headings[i] = (i % 35 == 0) ? 361.0 : ((i % 40 == 0) ? 360.0 : rng.nextDouble() * 359.9);
        }
        sampleVm = new TelemetryRecordVm(
                "550e8400-e29b-41d4-a716-446655440000",
                "550e8400-e29b-41d4-a716-446655440001",
                "660e8400-e29b-41d4-a716-446655440002",
                10.7780123, 106.7020456, 85.2, 14.5, 45.0, 1.5, -0.8, 45.0, 82.5,
                ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, ZoneOffset.UTC),
                65.0, 0.5, 48.4, 34.2, 240.0, 91.5, 0.9, 14, "AUTO", "ACTIVE", "SIMULATOR",
                List.of(4200.0, 4195.0, 4210.0, 4202.0), List.of(), List.of(),
                RidOperationalStatus.AIRBORNE, HorizontalAccuracy.HA_3M, VerticalAccuracy.VA_10M,
                SpeedAccuracy.SA_1MPS, HeightReferenceType.GROUND_LEVEL, 0.1, null);
    }

    @Benchmark
    public void normalizeAstm1000Packets(Blackhole bh) {
        int count = 0;
        for (int i = 0; i < BATCH; i++) {
            if (policy.normalizeHeight(heights[i]) != null) count++;
            if (policy.normalizeSpeed(speeds[i]) != null) count++;
            if (policy.normalizeVerticalSpeed(vSpeeds[i]) != null) count++;
            if (policy.normalizeHeading(headings[i]) != null) count++;
            if (policy.resolveOperationalStatus(null, "ACTIVE", "AUTO", "f-1", 60.0, 12.0) != null) count++;
        }
        bh.consume(count);
    }

    @Benchmark
    public void serializeTelemetryRecordVm1x(Blackhole bh) throws Exception {
        bh.consume(mapper.writeValueAsString(sampleVm));
    }

    @Benchmark
    public void serializeTelemetryRecordVm6x(Blackhole bh) throws Exception {
        for (int i = 0; i < 6; i++) {
            bh.consume(mapper.writeValueAsString(sampleVm));
        }
    }
}
