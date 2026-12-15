package com.utm.intelligence.benchmark;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.utm.intelligence.foresight.application.ForesightService;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkScenarioExecutor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

@DisplayName("Monte Carlo Benchmark Runner (Phase 2 Quantitative Ablation Study)")
public class ForesightMonteCarloBenchmarkRunner {

    private static final int DEFAULT_DURATION_SEC = 260;
    private static final int[] DENSITIES = {10, 25, 50, 100};

    public static RunMetrics runSingleScenario(ScenarioParams params) {
        return BenchmarkScenarioExecutor.runSingleScenario(params);
    }

    @Test
    @EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
    @DisplayName("Execute Full Monte Carlo Suite (Ablation 10-100 UAVs, Component Ablation & Perturbation Sweep)")
    void executeFullBenchmarkSuite() throws Exception {
        int seeds = Integer.parseInt(System.getProperty("benchmark.seeds", "50"));
        Path resultsDir = resolveResultsDir();
        Files.createDirectories(resultsDir);

        int workerThreads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        System.out.printf(Locale.US,
                "Running DROPS-UTM Monte Carlo Benchmark: seeds=%d, threads=%d, outDir=%s%n",
                seeds, workerThreads, resultsDir.toAbsolutePath());

        Logger foresightLogger = LoggerFactory.getLogger(ForesightService.class) instanceof Logger l ? l : null;
        Level prevLevel = foresightLogger != null ? foresightLogger.getLevel() : null;
        if (foresightLogger != null) {
            foresightLogger.setLevel(Level.WARN);
        }

        long suiteStart = System.currentTimeMillis();
        try {
            try (ExecutorService pool = Executors.newFixedThreadPool(workerThreads)) {
                // Warm up JVM JIT across 4D simulation & Intent Caching before timing runs
                runSingleScenario(new ScenarioParams(
                        AblationMode.TWO_LAYER_HYBRID_AI, 25, 999L, DEFAULT_DURATION_SEC,
                        8.0, 12.0, true, 2, 3.0, 1, 2, true, true, "warmup"));

                List<ScenarioParams> ablationTasks = buildAblationTasks(seeds);
                List<RunMetrics> ablationResults = runBatch(pool, "ablation", ablationTasks);
                ablationResults.sort(Comparator
                        .comparing((RunMetrics m) -> m.mode().ordinal())
                        .thenComparingInt(RunMetrics::uavCount)
                        .thenComparingLong(RunMetrics::seed));
                writeCsv(resultsDir.resolve("ablation_runs.csv"), ablationResults);
                printSummary("EXPERIMENT 1: MAIN ABLATION STUDY", ablationResults);

                List<ScenarioParams> componentTasks = buildComponentAblationTasks(seeds);
                List<RunMetrics> componentResults = runBatch(pool, "component", componentTasks);
                componentResults.sort(Comparator
                        .comparing(RunMetrics::scenarioTag)
                        .thenComparingLong(RunMetrics::seed));
                writeCsv(resultsDir.resolve("component_ablation.csv"), componentResults);
                printSummary("EXPERIMENT 2: UNCERTAINTY TUBE & A* COMPONENT ABLATION", componentResults);

                int robustnessSeeds = Math.min(20, seeds);
                List<ScenarioParams> robustnessTasks = buildRobustnessTasks(robustnessSeeds);
                List<RunMetrics> robustnessResults = runBatch(pool, "robustness", robustnessTasks);
                robustnessResults.sort(Comparator
                        .comparingDouble(RunMetrics::gpsNoiseSigmaM)
                        .thenComparingInt(RunMetrics::c2LatencyMaxSec)
                        .thenComparingLong(RunMetrics::seed));
                writeCsv(resultsDir.resolve("robustness_noise_latency.csv"), robustnessResults);
                printSummary("EXPERIMENT 3: GPS NOISE & C2 LATENCY ROBUSTNESS", robustnessResults);
            }
        } finally {
            if (foresightLogger != null) {
                foresightLogger.setLevel(prevLevel);
            }
        }

        double elapsedSec = (System.currentTimeMillis() - suiteStart) / 1000.0;
        System.out.printf(Locale.US, "Completed all Monte Carlo experiments in %.1f s%n", elapsedSec);
    }

    private List<ScenarioParams> buildAblationTasks(int seeds) {
        List<ScenarioParams> tasks = new ArrayList<>();
        for (int n : DENSITIES) {
            for (int s = 1; s <= seeds; s++) {
                long seed = 10_000L + s;
                for (AblationMode mode : AblationMode.values()) {
                    tasks.add(new ScenarioParams(
                            mode,
                            n,
                            seed,
                            DEFAULT_DURATION_SEC,
                            8.0,
                            12.0,
                            true,
                            2,
                            3.0,
                            1,
                            2,
                            true,
                            true,
                            "ablation"));
                }
            }
        }
        return tasks;
    }

    private List<ScenarioParams> buildComponentAblationTasks(int seeds) {
        List<ScenarioParams> tasks = new ArrayList<>();
        for (int s = 1; s <= seeds; s++) {
            long seed = 20_000L + s;
            tasks.add(new ScenarioParams(
                    AblationMode.TWO_LAYER_DETERMINISTIC,
                    50,
                    seed,
                    DEFAULT_DURATION_SEC,
                    15.0,
                    22.0,
                    true,
                    2,
                    5.0,
                    1,
                    3,
                    false,
                    false,
                    "static_fixed"));
            tasks.add(new ScenarioParams(
                    AblationMode.TWO_LAYER_DETERMINISTIC,
                    50,
                    seed,
                    DEFAULT_DURATION_SEC,
                    15.0,
                    22.0,
                    true,
                    2,
                    5.0,
                    1,
                    3,
                    true,
                    true,
                    "adaptive_tube_astar"));
        }
        return tasks;
    }

    private List<ScenarioParams> buildRobustnessTasks(int seeds) {
        List<ScenarioParams> tasks = new ArrayList<>();
        double[] gpsSigmas = {0.0, 5.0, 10.0};
        int[] c2Latencies = {0, 2, 5};
        for (double gps : gpsSigmas) {
            for (int c2 : c2Latencies) {
                for (int s = 1; s <= seeds; s++) {
                    long seed = 30_000L + s;
                    tasks.add(new ScenarioParams(
                            AblationMode.TWO_LAYER_HYBRID_AI,
                            50,
                            seed,
                            DEFAULT_DURATION_SEC,
                            8.0,
                            12.0,
                            true,
                            2,
                            gps,
                            c2,
                            c2,
                            true,
                            true,
                            String.format(Locale.US, "gps%.0f_c2%d", gps, c2)));
                }
            }
        }
        return tasks;
    }

    private List<RunMetrics> runBatch(ExecutorService pool, String batchName, List<ScenarioParams> tasks)
            throws InterruptedException, ExecutionException {
        CompletionService<RunMetrics> completion = new ExecutorCompletionService<>(pool);
        for (ScenarioParams p : tasks) {
            completion.submit(() -> runSingleScenario(p));
        }
        List<RunMetrics> results = new ArrayList<>(tasks.size());
        long startMs = System.currentTimeMillis();
        for (int i = 1; i <= tasks.size(); i++) {
            results.add(completion.take().get());
            if (i % 100 == 0 || i == tasks.size()) {
                double sec = (System.currentTimeMillis() - startMs) / 1000.0;
                System.out.printf(Locale.US, "[%s] completed %d/%d runs (%.1fs)%n", batchName, i, tasks.size(), sec);
            }
        }
        return results;
    }

    private void writeCsv(Path path, List<RunMetrics> rows) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write(RunMetrics.csvHeader());
            writer.newLine();
            for (RunMetrics row : rows) {
                writer.write(row.toCsvRow());
                writer.newLine();
            }
        }
    }

    private void printSummary(String title, List<RunMetrics> rows) {
        System.out.println("=== " + title + " ===");
        Map<String, List<RunMetrics>> grouped = rows.stream()
                .collect(Collectors.groupingBy(r -> String.format(
                        Locale.US, "%-24s | N=%3d | %s", r.mode(), r.uavCount(), r.scenarioTag())));
        grouped.keySet().stream().sorted().forEach(k -> {
            List<RunMetrics> g = grouped.get(k);
            double meanNmac = g.stream().mapToInt(RunMetrics::nmacCount).average().orElse(0.0);
            double meanLos = g.stream().mapToInt(RunMetrics::losCount).average().orElse(0.0);
            double meanNfz = g.stream().mapToInt(RunMetrics::nfzBreachCount).average().orElse(0.0);
            double meanAcas = g.stream().mapToInt(RunMetrics::acasRaTriggerCount).average().orElse(0.0);
            double meanL1Pct = g.stream().mapToDouble(RunMetrics::layer1InterceptionRatePct).average().orElse(0.0);
            double meanDelay = g.stream().mapToDouble(RunMetrics::meanDelaySec).average().orElse(0.0);
            double meanDWh = g.stream().mapToDouble(RunMetrics::meanDeltaWh).average().orElse(0.0);
            double meanTickP95 = g.stream().mapToDouble(RunMetrics::tickLatencyP95Ms).average().orElse(0.0);
            System.out.printf(Locale.US,
                    "%s | NMAC=%.2f | LoS=%.2f | NFZ=%.2f | ACAS=%.2f | L1=%.1f%% | dT=%.1fs | dWh=%.2f | tickP95=%.1fms%n",
                    k, meanNmac, meanLos, meanNfz, meanAcas, meanL1Pct, meanDelay, meanDWh, meanTickP95);
        });
    }

    private Path resolveResultsDir() {
        String prop = System.getProperty("benchmark.outDir");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop.trim());
        }
        if (Files.isDirectory(Path.of("intelligence")) && Files.exists(Path.of("pom.xml"))) {
            return Path.of("benchmarks", "results");
        }
        return Path.of("..", "benchmarks", "results").normalize();
    }
}
