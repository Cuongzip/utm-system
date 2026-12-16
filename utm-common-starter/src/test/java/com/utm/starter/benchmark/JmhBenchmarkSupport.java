package com.utm.starter.benchmark;

import org.openjdk.jmh.profile.GCProfiler;
import org.openjdk.jmh.results.Result;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.ChainedOptionsBuilder;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class JmhBenchmarkSupport {

    private JmhBenchmarkSupport() {
    }

    public static Options buildOptions(Class<?> benchmarkClass) {
        int forks = Integer.getInteger("jmh.forks", 1);
        int warmupIterations = Integer.getInteger("jmh.warmupIterations", 2);
        long warmupTimeMs = Long.getLong("jmh.warmupTimeMs", 300L);
        int measurementIterations = Integer.getInteger("jmh.measurementIterations", 3);
        long measurementTimeMs = Long.getLong("jmh.measurementTimeMs", 300L);
        boolean enableGc = Boolean.parseBoolean(System.getProperty("jmh.gc", "true"));
        ChainedOptionsBuilder builder = new OptionsBuilder()
                .include("^" + Pattern.quote(benchmarkClass.getName()) + "\\.")
                .forks(forks)
                .warmupIterations(warmupIterations)
                .warmupTime(TimeValue.milliseconds(warmupTimeMs))
                .measurementIterations(measurementIterations)
                .measurementTime(TimeValue.milliseconds(measurementTimeMs))
                .shouldFailOnError(true)
                .jvmArgs("-Xms128m", "-Xmx512m");
        if (enableGc) {
            builder.addProfiler(GCProfiler.class);
        }
        return builder.build();
    }

    public static Collection<RunResult> runAndPrint(Class<?> benchmarkClass) throws RunnerException {
        Collection<RunResult> results = new Runner(buildOptions(benchmarkClass)).run();
        for (RunResult rr : results) {
            Result<?> primary = rr.getPrimaryResult();
            double scoreUs = primary.getScore();
            double opsPerSec = scoreUs > 0.0 ? 1_000_000.0 / scoreUs : 0.0;
            String alloc = formatAllocBytesPerOp(rr.getSecondaryResults());
            String params = rr.getParams().getParamsKeys().isEmpty()
                    ? ""
                    : " " + rr.getParams().getParamsKeys().stream()
                            .map(k -> k + "=" + rr.getParams().getParam(k))
                            .toList();
            System.out.printf(
                    Locale.US,
                    "[JMH] %s%s => %.3f +/- %.3f %s (%.1f ops/s, %s)%n",
                    rr.getParams().getBenchmark(),
                    params,
                    scoreUs,
                    primary.getScoreError(),
                    primary.getScoreUnit(),
                    opsPerSec,
                    alloc);
        }
        return results;
    }

    @SuppressWarnings("rawtypes")
    private static String formatAllocBytesPerOp(Map<String, Result> secondary) {
        if (secondary == null) {
            return "alloc=n/a";
        }
        Result<?> norm = secondary.get("gc.alloc.rate.norm");
        if (norm == null) {
            norm = secondary.get("·gc.alloc.rate.norm");
        }
        if (norm == null) {
            return "alloc=n/a";
        }
        return String.format(Locale.US, "alloc=%.1f %s", norm.getScore(), norm.getScoreUnit());
    }
}
