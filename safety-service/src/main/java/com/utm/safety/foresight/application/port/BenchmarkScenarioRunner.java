package com.utm.safety.foresight.application.port;

import com.utm.safety.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.safety.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;

import java.util.function.BooleanSupplier;

@FunctionalInterface
public interface BenchmarkScenarioRunner {

    RunMetrics runSingleScenario(ScenarioParams params, BooleanSupplier cancelRequested);
}
