package com.utm.safety.foresight;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.safety.foresight.application.ForesightBenchmarkService;
import com.utm.safety.foresight.application.ForesightBenchmarkUseCase;
import com.utm.safety.foresight.application.ForesightService;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import com.utm.safety.foresight.application.port.ForesightStateStore;
import com.utm.safety.foresight.domain.DynamicUncertaintyModel;
import com.utm.safety.foresight.domain.LocalAStarPathfinder;
import com.utm.safety.foresight.domain.MultiObjectiveCostEvaluator;
import com.utm.safety.foresight.infrastructure.benchmark.BenchmarkScenarioExecutor;
import com.utm.safety.foresight.infrastructure.redis.RedisForesightStateStore;

import java.time.Clock;

public final class ForesightTestAssembler {

    private ForesightTestAssembler() {
    }

    public static ForesightService foresightService(
            ForesightInteropPort interopClient,
            LlmReasoningClient llmClient) {
        return foresightService(interopClient, llmClient, RedisForesightStateStore.inMemory());
    }

    public static ForesightService foresightService(
            ForesightInteropPort interopClient,
            LlmReasoningClient llmClient,
            ForesightStateStore stateStore) {
        return ForesightService.createStandalone(
                interopClient, llmClient, stateStore,
                DynamicUncertaintyModel.defaultModel(), new MultiObjectiveCostEvaluator(),
                new LocalAStarPathfinder(), Clock.systemUTC(), true);
    }

    public static ForesightService foresightService(
            ForesightInteropPort interopClient,
            LlmReasoningClient llmClient,
            DynamicUncertaintyModel uncertaintyModel,
            MultiObjectiveCostEvaluator costEvaluator,
            LocalAStarPathfinder pathfinder,
            Clock clock,
            boolean scheduleWallClockResumeTimers) {
        return ForesightService.createStandalone(
                interopClient, llmClient, RedisForesightStateStore.inMemory(),
                uncertaintyModel, costEvaluator, pathfinder, clock, scheduleWallClockResumeTimers);
    }

    public static ForesightBenchmarkService benchmarkService() {
        return new ForesightBenchmarkService(new ForesightBenchmarkUseCase(new BenchmarkScenarioExecutor()));
    }
}
