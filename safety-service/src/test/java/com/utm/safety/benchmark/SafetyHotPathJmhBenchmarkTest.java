package com.utm.safety.benchmark;

import com.utm.starter.benchmark.JmhBenchmarkSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openjdk.jmh.results.RunResult;

import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JMH Benchmark: Safety Service Conflict, Foresight & Emergency Hot Paths")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class SafetyHotPathJmhBenchmarkTest {

    @Test
    void runConflictAndEmergencyBenchmarks() throws Exception {
        Collection<RunResult> results = JmhBenchmarkSupport.runAndPrint(ConflictAndEmergencyJmhBenchmark.class);
        assertThat(results).hasSize(9);
    }

    @Test
    void runForesightBenchmarks() throws Exception {
        Collection<RunResult> results = JmhBenchmarkSupport.runAndPrint(ForesightJmhBenchmark.class);
        assertThat(results).hasSize(7);
    }
}
