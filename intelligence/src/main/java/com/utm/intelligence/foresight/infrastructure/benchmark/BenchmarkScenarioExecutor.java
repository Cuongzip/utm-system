package com.utm.intelligence.foresight.infrastructure.benchmark;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.intelligence.foresight.api.viewmodel.ForesightTimelineVm;
import com.utm.intelligence.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.intelligence.foresight.application.ForesightService;
import com.utm.intelligence.foresight.application.port.BenchmarkScenarioRunner;
import com.utm.intelligence.foresight.domain.DynamicUncertaintyModel;
import com.utm.intelligence.foresight.domain.LocalAStarPathfinder;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkScenarioGenerator.GeneratedScenario;
import com.utm.intelligence.foresight.infrastructure.redis.RedisForesightStateStore;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;

@Component
public final class BenchmarkScenarioExecutor implements BenchmarkScenarioRunner {

    @Override
    public RunMetrics runSingleScenario(ScenarioParams params, BooleanSupplier cancelRequested) {
        return executeScenario(params, cancelRequested);
    }

    public static RunMetrics runSingleScenario(ScenarioParams params) {
        return executeScenario(params, () -> false);
    }

    public static RunMetrics executeScenario(ScenarioParams params, BooleanSupplier cancelRequested) {
        MutableSimClock clock = new MutableSimClock(Instant.parse("2026-12-04T02:00:00Z"));
        GeneratedScenario scenario = BenchmarkScenarioGenerator.generate(params);
        BenchmarkWorldInteropClient world = new BenchmarkWorldInteropClient(params, scenario);

        if (params.mode() == AblationMode.BASELINE || params.mode() == AblationMode.ACAS_ONLY) {
            for (int t = 1; t <= params.durationSec(); t++) {
                if (cancelRequested != null && cancelRequested.getAsBoolean()) {
                    return null;
                }
                clock.advanceSeconds(1);
                world.stepOneSecond(t);
            }
            return world.summarize(List.of());
        }

        DynamicUncertaintyModel uncertaintyModel = new DynamicUncertaintyModel(
                params.uncertaintyTubeEnabled(),
                DynamicUncertaintyModel.DEFAULT_BASE_HORIZ_M,
                DynamicUncertaintyModel.DEFAULT_BASE_VERT_M,
                DynamicUncertaintyModel.DEFAULT_BASE_HORIZ_DRIFT_MPS,
                DynamicUncertaintyModel.DEFAULT_WIND_COEFF,
                DynamicUncertaintyModel.DEFAULT_MAX_HORIZ_EXPANSION_M,
                DynamicUncertaintyModel.DEFAULT_BASE_VERT_DRIFT_MPS,
                DynamicUncertaintyModel.DEFAULT_MAX_VERT_EXPANSION_M);
        LocalAStarPathfinder aStarPathfinder = new LocalAStarPathfinder(
                params.aStarEnabled(),
                LocalAStarPathfinder.DEFAULT_CELL_SIZE_M,
                LocalAStarPathfinder.DEFAULT_NFZ_BUFFER_M);
        MultiObjectiveCostEvaluator costEvaluator = new MultiObjectiveCostEvaluator();

        boolean hybridAi = params.mode() == AblationMode.TWO_LAYER_HYBRID_AI;
        SimulatedLlmReasoningClient simLlm = hybridAi ? new SimulatedLlmReasoningClient(params.seed()) : null;
        LlmReasoningClient llmClient = hybridAi
                ? simLlm
                : new LlmReasoningClient("", "https://disabled.local", "claude-haiku-4-5-20251001", 5000);

        ForesightService foresight = ForesightService.createStandalone(
                world,
                llmClient,
                RedisForesightStateStore.inMemory(),
                uncertaintyModel,
                costEvaluator,
                aStarPathfinder,
                clock,
                false);

        try {
            for (int t = 1; t <= params.durationSec(); t++) {
                if (cancelRequested != null && cancelRequested.getAsBoolean()) {
                    return null;
                }
                clock.advanceSeconds(1);
                world.stepOneSecond(t);

                if (hybridAi && t % 5 == 0) {
                    ForesightTimelineVm preview = foresight.predict(180, 10, List.of());
                    for (PredictedConflictVm pc : preview.predictedConflicts()) {
                        if (pc.timeToConflictSec() > 45 && pc.timeToConflictSec() <= 150
                                && !world.hasAdvisedConflict(pc.id())) {
                            foresight.advise(pc);
                            world.recordAdvisedConflict(pc.id());
                        }
                    }
                }

                if (t % 5 == 0) {
                    int beforeResolved = world.getLayer1ResolvedCount();
                    long t0 = System.nanoTime();
                    foresight.evaluateAutoDeconflictionTick();
                    double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
                    world.recordTickLatencyMs(elapsedMs);
                    if (world.getLayer1ResolvedCount() > beforeResolved) {
                        world.recordAutoAtcExecLatencyMs(elapsedMs);
                    }
                }
            }
        } finally {
            foresight.shutdown();
        }

        return world.summarize(simLlm != null ? simLlm.getSimulatedColdLatenciesMs() : List.of());
    }
}
