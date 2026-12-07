import type zod from "zod";
import type { LocalizedMessageLike } from "@/utils";
import type {
    startRunBody,
    getRunResponse,
    predictResponse,
    adviseBody,
    adviseResponse,
    simulateResolutionBody,
    chatBody,
    chatResponse,
    getFlightBriefingResponse,
    assessFlightResponse,
} from "@/generated/intelligence";

export type ForesightPrediction = NonNullable<zod.infer<typeof predictResponse>>;
export type ForesightPredictedConflict = NonNullable<
    NonNullable<ForesightPrediction["predictedConflicts"]>[number]
>;
export type ForesightScheduledManeuver = NonNullable<
    NonNullable<ForesightPrediction["scheduledManeuvers"]>[number]
>;
export const SCHEDULED_MANEUVER_STATUS = {
    ARMED: "ARMED",
    EXECUTING: "EXECUTING",
} as const;
export type ScheduledManeuverStatus =
    (typeof SCHEDULED_MANEUVER_STATUS)[keyof typeof SCHEDULED_MANEUVER_STATUS];
export type ForesightAutoResolutionEvent = NonNullable<ForesightPrediction["lastAutoResolution"]>;
export interface ForesightAutoConfig {
    enabled: boolean;
    reactionTimeoutSec: number;
    hardTcpaFloorSec: number;
}
export type ForesightAdvisePayload = zod.infer<typeof adviseBody>;
type GeneratedForesightAdvice = NonNullable<zod.infer<typeof adviseResponse>>;
type GeneratedForesightOption = NonNullable<
    NonNullable<GeneratedForesightAdvice["options"]>[number]
>;
export type ForesightResolutionOption = GeneratedForesightOption & {
    labelMessage?: LocalizedMessageLike;
    rationaleMessage?: LocalizedMessageLike;
    sideEffectsMessage?: LocalizedMessageLike;
};
export type ForesightAdvice = Omit<GeneratedForesightAdvice, "options"> & {
    summaryMessage?: LocalizedMessageLike;
    causeMessage?: LocalizedMessageLike;
    options?: ForesightResolutionOption[];
    encounterGeometry?: string | null;
    giveWayFlightId?: string | null;
    rightOfWayRule?: string | null;
};
export type SimulateResolutionPayload = zod.infer<typeof simulateResolutionBody>;

export interface ForesightResolutionManeuver {
    objectId?: string;
    kind?: string;
    delaySec?: number;
    altitudeDeltaM?: number;
    lateralOffsetM?: number;
    targetSpeedMps?: number;
}

export interface ApplyForesightResolutionPayload {
    maneuver: ForesightResolutionManeuver;
    conflictId?: string;
    horizon?: number;
    step?: number;
}

export interface ForesightDemoState {
    active: boolean;
    flightIds?: string[];
}

type CopilotChatPayload = zod.infer<typeof chatBody>;
export type CopilotMessage = NonNullable<NonNullable<CopilotChatPayload["messages"]>[number]>;
export type CopilotChatResponse = NonNullable<zod.infer<typeof chatResponse>>;
export type CopilotToolTraceItem = NonNullable<
    NonNullable<CopilotChatResponse["toolTrace"]>[number]
>;
export type CopilotProposedAction = NonNullable<
    NonNullable<CopilotChatResponse["proposedActions"]>[number]
>;

export type FlightBriefing = NonNullable<zod.infer<typeof getFlightBriefingResponse>>;
type GeneratedFlightAssessment = NonNullable<zod.infer<typeof assessFlightResponse>>;
export type FlightAssessment = Omit<GeneratedFlightAssessment, "ai"> & {
    ai?: NonNullable<GeneratedFlightAssessment["ai"]> & {
        blockingReasonMessages?: LocalizedMessageLike[];
        conditionMessages?: LocalizedMessageLike[];
        humanSummaryMessage?: LocalizedMessageLike;
    };
};

export type BenchmarkMode = zod.infer<typeof startRunBody>["modes"][number];

export const BENCHMARK_MODE = {
    BASELINE: "BASELINE",
    ACAS_ONLY: "ACAS_ONLY",
    TWO_LAYER_DETERMINISTIC: "TWO_LAYER_DETERMINISTIC",
    TWO_LAYER_HYBRID_AI: "TWO_LAYER_HYBRID_AI",
} as const satisfies Record<string, BenchmarkMode>;

export const BENCHMARK_MODES = Object.values(BENCHMARK_MODE) as readonly BenchmarkMode[];

export type BenchmarkJobStatus = NonNullable<zod.infer<typeof getRunResponse>["status"]>;

export const BENCHMARK_JOB_STATUSES = {
    RUNNING: "RUNNING",
    COMPLETED: "COMPLETED",
    CANCELLED: "CANCELLED",
    FAILED: "FAILED",
} as const satisfies Record<string, BenchmarkJobStatus>;

export const BENCHMARK_JOB_STATUS_OPTIONS = Object.values(
    BENCHMARK_JOB_STATUSES
) as readonly BenchmarkJobStatus[];

export type BenchmarkRunPayload = zod.infer<typeof startRunBody>;
export type BenchmarkJob = NonNullable<zod.infer<typeof getRunResponse>>;
export type BenchmarkModeSummary = NonNullable<NonNullable<BenchmarkJob["summaries"]>[number]>;
export type BenchmarkRunItem = NonNullable<NonNullable<BenchmarkJob["runs"]>[number]>;
