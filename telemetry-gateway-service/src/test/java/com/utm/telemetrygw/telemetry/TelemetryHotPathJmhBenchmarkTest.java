package com.utm.telemetrygw.telemetry;

import com.utm.starter.benchmark.JmhBenchmarkSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openjdk.jmh.results.RunResult;

import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JMH Benchmark: Telemetry Normalization & Serialization Hot Paths")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class TelemetryHotPathJmhBenchmarkTest {

    @Test
    void runTelemetryBenchmarks() throws Exception {
        Collection<RunResult> results = JmhBenchmarkSupport.runAndPrint(TelemetryHotPathJmhBenchmark.class);
        assertThat(results).hasSize(3);
    }
}
