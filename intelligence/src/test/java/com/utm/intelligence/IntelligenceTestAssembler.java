package com.utm.intelligence;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.intelligence.ai.application.BriefingAssemblyUseCase;
import com.utm.intelligence.ai.application.BriefingService;
import com.utm.intelligence.ai.application.CopilotChatUseCase;
import com.utm.intelligence.ai.application.CopilotService;
import com.utm.intelligence.ai.application.CopilotSummaryFormatter;
import com.utm.intelligence.ai.application.CopilotToolRegistry;
import com.utm.intelligence.ai.domain.BriefingRiskEvaluator;
import com.utm.intelligence.demo.application.ForesightDemoLauncherUseCase;
import com.utm.intelligence.demo.infrastructure.client.DemoFlightLauncherHttpClient;
import com.utm.intelligence.demo.infrastructure.client.DemoScenarioCleanupHttpClient;
import com.utm.intelligence.demo.infrastructure.redis.RedisDemoStateStore;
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

    public static ForesightDemoLauncherUseCase demoLauncherUseCase(
            IntelligenceInteropClientService interopClient) {
        return new ForesightDemoLauncherUseCase(interopClient, RedisDemoStateStore.inMemory(), Clock.systemUTC());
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
