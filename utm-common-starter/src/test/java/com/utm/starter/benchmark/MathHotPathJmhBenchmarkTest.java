package com.utm.starter.benchmark;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openjdk.jmh.results.RunResult;

import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JMH Benchmark: GeoMath & EnergyMath Hot Paths")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class MathHotPathJmhBenchmarkTest {

    @Test
    void runMathBenchmarks() throws Exception {
        Collection<RunResult> results = JmhBenchmarkSupport.runAndPrint(MathHotPathJmhBenchmark.class);
        assertThat(results).hasSize(2);
    }
}
