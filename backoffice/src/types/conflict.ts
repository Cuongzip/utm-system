import type zod from "zod";
import type { LocalizedMessageLike } from "@/utils";
import type {
    getAllConflictsQueryParams,
    getConflictByIdResponse,
    resolveConflictBody,
    evaluateConflictsResponse,
} from "@/generated/conflict";

type ConflictSeverity = NonNullable<zod.infer<typeof getConflictByIdResponse>["severity"]>;
export type ResolutionStrategy = NonNullable<
    zod.infer<typeof getConflictByIdResponse>["resolutionStrategy"]
>;
type ConflictStatus = NonNullable<zod.infer<typeof getConflictByIdResponse>["status"]>;

export const CONFLICT_SEVERITY = {
    EMERGENCY: "emergency",
    CRITICAL: "critical",
    WARNING: "warning",
    HIGH: "high",
    MEDIUM: "medium",
    LOW: "low",
} as const satisfies Record<string, ConflictSeverity>;

export const CONFLICT_SEVERITIES = Object.values(CONFLICT_SEVERITY) as readonly ConflictSeverity[];

export const DEFAULT_CONFLICT_SEVERITY = CONFLICT_SEVERITY.WARNING;

export const CONFLICT_STATUS = {
    DETECTED: "detected",
    NOTIFIED: "notified",
    ACKNOWLEDGED: "acknowledged",
    RESOLVING: "resolving",
    RESOLVED: "resolved",
    DISMISSED: "dismissed",
} as const satisfies Record<string, ConflictStatus>;

export const RESOLUTION_STRATEGY = {
    HOVER: "hover",
    REROUTE: "reroute",
    DIVERT_ALTITUDE: "divert_altitude",
    RETURN_TO_BASE: "return_to_base",
    SPEED_ADJUSTMENT: "speed_adjustment",
    ALTITUDE_CHANGE: "altitude_change",
    HOLD: "hold",
    AUTO_CLEARED: "auto_cleared",
} as const satisfies Record<string, ResolutionStrategy>;

export const RESOLUTION_STRATEGIES = Object.values(
    RESOLUTION_STRATEGY
) as readonly ResolutionStrategy[];

export type ConflictQueryParams = zod.infer<typeof getAllConflictsQueryParams>;
export type ConflictScanResult = zod.infer<typeof evaluateConflictsResponse>;
export type ResolveConflictPayload = zod.infer<typeof resolveConflictBody>;

export type Conflict = NonNullable<zod.infer<typeof getConflictByIdResponse>> & {
    id: string;
};

export interface ResolutionAdviceOption {
    strategy: string;
    rank: number;
    commandType: string;
    recommendedActions: Record<string, unknown>;
    expectedSeparationGainM: number;
    estimatedDelaySeconds: number;
    rationale: string;
    rationaleMessage?: LocalizedMessageLike;
}

export const SERA_RULE_KEYS = [
    "SERA_3210_MANNED_PRIORITY",
    "SERA_3210_SPECIAL_OPS",
    "SERA_3210_PRIORITY",
    "SERA_3210_OVERTAKING_YIELDS",
    "SERA_3210_HEAD_ON_BOTH_RIGHT",
    "SERA_3210_CROSSING_RIGHT_YIELDS",
    "SERA_3210_UNCLASSIFIED",
    "AIRSPACE_COMPLIANCE",
    "CONTINGENCY_COMPLIANCE",
    "WEATHER_COMPLIANCE",
] as const;

export type SeraRuleKey = (typeof SERA_RULE_KEYS)[number];

export function isSeraRuleKey(value?: string | null): value is SeraRuleKey {
    return Boolean(value && (SERA_RULE_KEYS as readonly string[]).includes(value));
}

export interface ConflictResolutionAdvice {
    conflictId: string;
    primaryFlightId: string;
    secondaryFlightId: string | null;
    conflictType: string | null;
    severity: string | null;
    options: ResolutionAdviceOption[];
    generatedAt: string;
    source?: string | null;
    summary?: string | null;
    summaryMessage?: LocalizedMessageLike | null;
    encounterGeometry?: string | null;
    giveWayFlightId?: string | null;
    rightOfWayRule?: string | null;
}
