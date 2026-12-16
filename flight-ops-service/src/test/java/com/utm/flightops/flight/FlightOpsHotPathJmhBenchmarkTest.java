package com.utm.flightops.flight;

import com.utm.starter.benchmark.JmhBenchmarkSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openjdk.jmh.results.RunResult;

import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JMH Benchmark: Flight Ops Hot Paths")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class FlightOpsHotPathJmhBenchmarkTest {

    @Test
    void runFlightOpsBenchmarks() throws Exception {
        Collection<RunResult> results = JmhBenchmarkSupport.runAndPrint(FlightOpsHotPathJmhBenchmark.class);
        assertThat(results).hasSize(7);
    }
}
