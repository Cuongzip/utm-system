package com.utm.contracts.trajectory;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openjdk.jmh.profile.GCProfiler;
import org.openjdk.jmh.results.Result;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.ChainedOptionsBuilder;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JMH Benchmark: Trajectory4DEngine Hot Paths")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class Trajectory4DJmhBenchmarkTest {

    @Test
    @SuppressWarnings("rawtypes")
    void runTrajectoryBenchmarks() throws Exception {
        ChainedOptionsBuilder builder = new OptionsBuilder()
                .include("^" + Pattern.quote(Trajectory4DJmhBenchmark.class.getName()) + "\\.")
                .forks(Integer.getInteger("jmh.forks", 1))
                .warmupIterations(Integer.getInteger("jmh.warmupIterations", 2))
                .warmupTime(TimeValue.milliseconds(Long.getLong("jmh.warmupTimeMs", 300L)))
                .measurementIterations(Integer.getInteger("jmh.measurementIterations", 3))
                .measurementTime(TimeValue.milliseconds(Long.getLong("jmh.measurementTimeMs", 300L)))
                .shouldFailOnError(true)
                .jvmArgs("-Xms128m", "-Xmx512m");
        if (Boolean.parseBoolean(System.getProperty("jmh.gc", "true"))) {
            builder.addProfiler(GCProfiler.class);
        }
        Collection<RunResult> results = new Runner(builder.build()).run();
        for (RunResult rr : results) {
            Result<?> primary = rr.getPrimaryResult();
            double scoreUs = primary.getScore();
            Map<String, Result> sec = rr.getSecondaryResults();
            Result<?> norm = sec == null ? null
                    : sec.getOrDefault("gc.alloc.rate.norm", sec.get("·gc.alloc.rate.norm"));
            String alloc = norm == null ? "alloc=n/a"
                    : String.format(Locale.US, "alloc=%.1f %s", norm.getScore(), norm.getScoreUnit());
            String params = rr.getParams().getParamsKeys().isEmpty() ? ""
                    : " " + rr.getParams().getParamsKeys().stream()
                            .map(k -> k + "=" + rr.getParams().getParam(k)).toList();
            System.out.printf(Locale.US, "[JMH] %s%s => %.3f +/- %.3f %s (%.1f ops/s, %s)%n",
                    rr.getParams().getBenchmark(), params, scoreUs, primary.getScoreError(),
                    primary.getScoreUnit(), scoreUs > 0.0 ? 1_000_000.0 / scoreUs : 0.0, alloc);
        }
        assertThat(results).hasSize(4);
    }
}
