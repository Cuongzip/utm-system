package com.utm.intelligence.benchmark;

import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: Headless Monte Carlo Benchmark Engine Smoke Verification")
class BenchmarkSmokeTest {

    @Test
    @DisplayName("Benchmark harness executes all 4 ablation configs with valid non-NaN metrics and fast intent-cached execution")
    void benchmarkHarness_allFourAblationModes_produceValidMetrics() {
        ScenarioParams baseParams = new ScenarioParams(
                AblationMode.BASELINE, 10, 10001L, 260,
                8.0, 12.0, true, 1, 2.0, 1, 2, true, true, "smoke");
        RunMetrics baseline = ForesightMonteCarloBenchmarkRunner.runSingleScenario(baseParams);

        ScenarioParams acasParams = new ScenarioParams(
                AblationMode.ACAS_ONLY, 10, 10001L, 260,
                8.0, 12.0, true, 1, 2.0, 1, 2, true, true, "smoke");
        RunMetrics acasOnly = ForesightMonteCarloBenchmarkRunner.runSingleScenario(acasParams);

        ScenarioParams detParams = new ScenarioParams(
                AblationMode.TWO_LAYER_DETERMINISTIC, 10, 10001L, 260,
                8.0, 12.0, true, 1, 2.0, 1, 2, true, true, "smoke");
        RunMetrics twoLayerDet = ForesightMonteCarloBenchmarkRunner.runSingleScenario(detParams);

        ScenarioParams aiParams = new ScenarioParams(
                AblationMode.TWO_LAYER_HYBRID_AI, 10, 10001L, 260,
                8.0, 12.0, true, 1, 2.0, 1, 2, true, true, "smoke");
        RunMetrics twoLayerAi = ForesightMonteCarloBenchmarkRunner.runSingleScenario(aiParams);

        assertThat(baseline.losCount()).isGreaterThan(0);
        assertThat(baseline.meanDeltaWh()).isLessThan(0.1);
        assertThat(baseline.missionCompletionRatePct()).isGreaterThan(50.0);
        assertThat(acasOnly.acasRaTriggerCount()).isGreaterThanOrEqualTo(0);

        assertThat(twoLayerDet.layer1ResolvedCount()).isGreaterThan(0);
        assertThat(twoLayerDet.nmacCount()).isLessThanOrEqualTo(baseline.nmacCount());

        assertThat(twoLayerAi.layer1ResolvedCount()).isGreaterThan(0);
        assertThat(twoLayerAi.coldLlmLatencyP50Ms()).isGreaterThan(1000.0);
        assertThat(twoLayerAi.autoAtcExecLatencyP95Ms()).isLessThan(200.0);
        assertThat(twoLayerAi.cacheHitRatePct()).isGreaterThan(0.0);
        assertThat(twoLayerAi.tickLatencyP95Ms()).isLessThan(200.0);
    }
}
