package com.utm.externalais;

import com.utm.externalais.ai.application.BriefingAssemblyUseCase;
import com.utm.externalais.ai.application.BriefingService;
import com.utm.externalais.ai.application.CopilotChatUseCase;
import com.utm.externalais.ai.application.CopilotService;
import com.utm.externalais.ai.application.CopilotSummaryFormatter;
import com.utm.externalais.ai.application.CopilotToolRegistry;
import com.utm.externalais.ai.application.port.AiInteropClientService;
import com.utm.externalais.ai.domain.BriefingRiskEvaluator;
import com.utm.externalais.ai.infrastructure.client.AiAirspaceHttpClient;
import com.utm.externalais.ai.infrastructure.client.AiFlightOperationsHttpClient;
import com.utm.externalais.ai.infrastructure.client.AiInteropClientServiceImpl;
import com.utm.externalais.ai.infrastructure.client.AiSafetyReadHttpClient;
import com.utm.externalais.ai.infrastructure.client.InProcessWeatherAisAdapter;
import com.utm.externalais.ai.infrastructure.client.UpstreamDegradationTracker;
import com.utm.externalais.ai.infrastructure.config.AiServiceUrlConfig;
import com.utm.externalais.weather.api.WeatherAisFeedPort;
import com.utm.starter.ai.LlmReasoningClient;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.web.client.RestClient;

import java.time.Clock;

public final class ExternalAisAiTestAssembler {

    private ExternalAisAiTestAssembler() {
    }

    public static BriefingService briefingService(
            AiInteropClientService interopClient,
            LlmReasoningClient llmClient) {
        return new BriefingService(new BriefingAssemblyUseCase(
                interopClient, llmClient, new BriefingRiskEvaluator()));
    }

    public static CopilotService copilotService(
            AiInteropClientService interopClient,
            BriefingService briefingService,
            LlmReasoningClient llmClient) {
        CopilotSummaryFormatter formatter = new CopilotSummaryFormatter();
        CopilotToolRegistry registry = new CopilotToolRegistry(interopClient, briefingService, formatter);
        CopilotChatUseCase chatUseCase = new CopilotChatUseCase(interopClient, llmClient, registry, formatter);
        return new CopilotService(chatUseCase, registry);
    }

    public static AiInteropClientServiceImpl interopClient(
            RestClient restClient,
            AiServiceUrlConfig urlConfig,
            WeatherAisFeedPort weatherFeedPort) {
        return interopClient(restClient, urlConfig, weatherFeedPort, new SimpleMeterRegistry(), Clock.systemUTC());
    }

    public static AiInteropClientServiceImpl interopClient(
            RestClient restClient,
            AiServiceUrlConfig urlConfig,
            WeatherAisFeedPort weatherFeedPort,
            MeterRegistry meterRegistry,
            Clock clock) {
        UpstreamDegradationTracker tracker = UpstreamDegradationTracker.forRegistry(meterRegistry);
        AiFlightOperationsHttpClient flightOps = new AiFlightOperationsHttpClient(restClient, urlConfig, tracker);
        AiAirspaceHttpClient airspace = new AiAirspaceHttpClient(restClient, urlConfig, tracker, clock);
        AiSafetyReadHttpClient safety = new AiSafetyReadHttpClient(restClient, urlConfig, tracker);
        InProcessWeatherAisAdapter weatherAdapter = new InProcessWeatherAisAdapter(weatherFeedPort, tracker, clock);
        return new AiInteropClientServiceImpl(flightOps, airspace, safety, weatherAdapter);
    }
}
