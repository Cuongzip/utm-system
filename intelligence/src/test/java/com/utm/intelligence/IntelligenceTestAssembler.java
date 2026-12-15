package com.utm.intelligence;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.intelligence.ai.application.BriefingAssemblyUseCase;
import com.utm.intelligence.ai.application.BriefingService;
import com.utm.intelligence.ai.application.CopilotChatUseCase;
import com.utm.intelligence.ai.application.CopilotService;
import com.utm.intelligence.ai.application.CopilotSummaryFormatter;
import com.utm.intelligence.ai.application.CopilotToolRegistry;
import com.utm.intelligence.ai.domain.BriefingRiskEvaluator;
import com.utm.intelligence.demo.infrastructure.client.DemoFlightLauncherHttpClient;
import com.utm.intelligence.demo.infrastructure.client.DemoScenarioCleanupHttpClient;
import com.utm.intelligence.foresight.application.ForesightBenchmarkService;
import com.utm.intelligence.foresight.application.ForesightBenchmarkUseCase;
import com.utm.intelligence.foresight.application.ForesightService;
import com.utm.intelligence.foresight.domain.DynamicUncertaintyModel;
import com.utm.intelligence.foresight.domain.LocalAStarPathfinder;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkScenarioExecutor;
import com.utm.intelligence.foresight.infrastructure.redis.RedisForesightStateStore;
import com.utm.intelligence.infrastructure.client.AirspaceWeatherHttpClient;
import com.utm.intelligence.infrastructure.client.FlightOperationsHttpClient;
import com.utm.intelligence.infrastructure.client.IntelligenceInteropClientServiceImpl;
import com.utm.intelligence.infrastructure.client.SafetyCoordinationHttpClient;
import com.utm.intelligence.infrastructure.client.SystemAuthHeaderSupport;
import com.utm.intelligence.infrastructure.client.UpstreamDegradationTracker;
import com.utm.intelligence.infrastructure.config.ServiceUrlConfig;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.web.client.RestClient;

import java.time.Clock;

public final class IntelligenceTestAssembler {

    private IntelligenceTestAssembler() {
    }

    public static BriefingService briefingService(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmClient) {
        return new BriefingService(new BriefingAssemblyUseCase(
                interopClient, llmClient, new BriefingRiskEvaluator()));
    }

    public static CopilotService copilotService(
            IntelligenceInteropClientService interopClient,
            BriefingService briefingService,
            LlmReasoningClient llmClient) {
        CopilotSummaryFormatter formatter = new CopilotSummaryFormatter();
        CopilotToolRegistry registry = new CopilotToolRegistry(interopClient, briefingService, formatter);
        CopilotChatUseCase chatUseCase = new CopilotChatUseCase(interopClient, llmClient, registry, formatter);
        return new CopilotService(chatUseCase, registry);
    }

    public static ForesightService foresightService(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmClient) {
        return ForesightService.createStandalone(
                interopClient, llmClient, RedisForesightStateStore.inMemory(),
                DynamicUncertaintyModel.defaultModel(), new MultiObjectiveCostEvaluator(),
                new LocalAStarPathfinder(), Clock.systemUTC(), true);
    }

    public static ForesightService foresightService(
            IntelligenceInteropClientService interopClient,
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

    public static IntelligenceInteropClientServiceImpl interopClient(
            RestClient restClient,
            ServiceUrlConfig urlConfig) {
        return interopClient(restClient, urlConfig, new SimpleMeterRegistry(), Clock.systemUTC());
    }

    public static IntelligenceInteropClientServiceImpl interopClient(
            RestClient restClient,
            ServiceUrlConfig urlConfig,
            MeterRegistry meterRegistry,
            Clock clock) {
        UpstreamDegradationTracker tracker = UpstreamDegradationTracker.forRegistry(meterRegistry);
        SystemAuthHeaderSupport auth = SystemAuthHeaderSupport.of(null);
        FlightOperationsHttpClient flightOps = new FlightOperationsHttpClient(restClient, urlConfig, tracker);
        AirspaceWeatherHttpClient airspaceWeather = new AirspaceWeatherHttpClient(restClient, urlConfig, tracker, clock);
        SafetyCoordinationHttpClient safety = new SafetyCoordinationHttpClient(restClient, urlConfig, auth, tracker, null);
        DemoScenarioCleanupHttpClient cleanup = new DemoScenarioCleanupHttpClient(
                restClient, urlConfig, auth, tracker, flightOps, safety);
        DemoFlightLauncherHttpClient launcher = new DemoFlightLauncherHttpClient(
                restClient, urlConfig, auth, tracker, flightOps, cleanup);
        return new IntelligenceInteropClientServiceImpl(flightOps, airspaceWeather, safety, launcher, cleanup);
    }
}
