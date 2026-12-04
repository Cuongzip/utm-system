import { apiClient, buildUrl } from "./apiClient";
import { API_ENDPOINTS } from "@/constants/apiEndpoints";
import type {
    ForesightPrediction,
    ForesightAdvisePayload,
    ForesightAdvice,
    SimulateResolutionPayload,
    ApplyForesightResolutionPayload,
    ForesightDemoState,
    ForesightAutoConfig,
    CopilotMessage,
    CopilotChatResponse,
    FlightBriefing,
    FlightAssessment,
    BenchmarkRunPayload,
    BenchmarkJob,
} from "@/types";

export const intelligenceService = {
    getFlightBriefing: async (flightId: string): Promise<FlightBriefing> => {
        return apiClient<FlightBriefing>(API_ENDPOINTS.INTELLIGENCE.BRIEFING_FLIGHT(flightId));
    },

    assessFlight: async (flightId: string): Promise<FlightAssessment> => {
        return apiClient<FlightAssessment>(API_ENDPOINTS.INTELLIGENCE.BRIEFING_ASSESS(flightId));
    },

    predictForesight: async (horizon = 300, step = 10): Promise<ForesightPrediction> => {
        const url = buildUrl(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_PREDICT, { horizon, step });
        return apiClient<ForesightPrediction>(url);
    },

    adviseForesight: async (payload: ForesightAdvisePayload): Promise<ForesightAdvice> => {
        return apiClient<ForesightAdvice>(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_ADVISE, {
            method: "POST",
            body: JSON.stringify(payload),
        });
    },

    simulateResolution: async (
        payload: SimulateResolutionPayload
    ): Promise<ForesightPrediction> => {
        return apiClient<ForesightPrediction>(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_SIMULATE, {
            method: "POST",
            body: JSON.stringify(payload),
        });
    },

    applyForesightResolution: async (
        payload: ApplyForesightResolutionPayload
    ): Promise<ForesightPrediction> => {
        return apiClient<ForesightPrediction>(
            API_ENDPOINTS.INTELLIGENCE.FORESIGHT_APPLY_RESOLUTION,
            {
                method: "POST",
                body: JSON.stringify(payload),
            }
        );
    },

    startForesightDemo: async (): Promise<ForesightDemoState> => {
        return apiClient<ForesightDemoState>(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_DEMO_START, {
            method: "POST",
        });
    },

    resetForesightDemo: async (): Promise<ForesightDemoState> => {
        return apiClient<ForesightDemoState>(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_DEMO_RESET, {
            method: "POST",
        });
    },

    setForesightAutoResolveConfig: async (enabled: boolean): Promise<ForesightAutoConfig> => {
        return apiClient<ForesightAutoConfig>(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_AUTO_CONFIG, {
            method: "POST",
            body: JSON.stringify({ enabled }),
        });
    },

    chatCopilot: async (messages: CopilotMessage[]): Promise<CopilotChatResponse> => {
        return apiClient<CopilotChatResponse>(API_ENDPOINTS.INTELLIGENCE.COPILOT_CHAT, {
            method: "POST",
            body: JSON.stringify({ messages }),
        });
    },

    executeProposedAction: async (
        method: string,
        path: string,
        body?: Record<string, unknown>
    ): Promise<unknown> => {
        const normalizedPath = path.startsWith("/api/api/")
            ? path
            : path.startsWith("/api/")
              ? `/api${path}`
              : `/api/api/v1/${path.replace(/^\/+/, "")}`;
        return apiClient<unknown>(normalizedPath, {
            method: method.toUpperCase(),
            ...(body && Object.keys(body).length > 0 ? { body: JSON.stringify(body) } : {}),
        });
    },

    startForesightBenchmark: async (payload: BenchmarkRunPayload): Promise<BenchmarkJob> => {
        return apiClient<BenchmarkJob>(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_BENCHMARK_RUNS, {
            method: "POST",
            body: JSON.stringify(payload),
        });
    },

    listForesightBenchmarks: async (): Promise<BenchmarkJob[]> => {
        return apiClient<BenchmarkJob[]>(API_ENDPOINTS.INTELLIGENCE.FORESIGHT_BENCHMARK_RUNS);
    },

    getForesightBenchmark: async (jobId: string): Promise<BenchmarkJob> => {
        return apiClient<BenchmarkJob>(
            API_ENDPOINTS.INTELLIGENCE.FORESIGHT_BENCHMARK_RUN_BY_ID(jobId)
        );
    },

    cancelForesightBenchmark: async (jobId: string): Promise<BenchmarkJob> => {
        return apiClient<BenchmarkJob>(
            API_ENDPOINTS.INTELLIGENCE.FORESIGHT_BENCHMARK_RUN_CANCEL(jobId),
            { method: "POST" }
        );
    },
};
