import type {
    AlertVmSeverity,
    AlertVmStatus,
    BenchmarkJobVmStatus,
    BenchmarkRunPostVmModesItem,
    ConflictVmResolutionStrategy,
    ConflictVmSeverity,
    ConflictVmStatus,
    EmergencyIncidentVmEmergencyType,
    EmergencyIncidentVmInterdictionOrderLevel,
    EmergencyIncidentVmResponseAction,
    EmergencyIncidentVmSeverity,
    EmergencyIncidentVmStatus,
    EmergencyIncidentVmVnAuthorityTier,
    OperationModeVmMode,
    RootCauseVmRootCause,
} from "@/generated/safety/model";

export const ALERT_STATUS = {
    ACTIVE: "ACTIVE",
    ACKNOWLEDGED: "ACKNOWLEDGED",
    RESOLVED: "RESOLVED",
    DISMISSED: "DISMISSED",
} as const satisfies Record<string, AlertVmStatus>;

export const ALERT_SEVERITY = {
    LOW: "LOW",
    MEDIUM: "MEDIUM",
    HIGH: "HIGH",
    CRITICAL: "CRITICAL",
} as const satisfies Record<string, AlertVmSeverity>;

export const CONFLICT_SEVERITY = {
    EMERGENCY: "emergency",
    CRITICAL: "critical",
    WARNING: "warning",
    HIGH: "high",
    MEDIUM: "medium",
    LOW: "low",
} as const satisfies Record<string, ConflictVmSeverity>;

export const CONFLICT_SEVERITIES = Object.values(
    CONFLICT_SEVERITY
) as readonly ConflictVmSeverity[];

export const DEFAULT_CONFLICT_SEVERITY = CONFLICT_SEVERITY.WARNING;

export const CONFLICT_STATUS = {
    DETECTED: "detected",
    NOTIFIED: "notified",
    ACKNOWLEDGED: "acknowledged",
    RESOLVING: "resolving",
    RESOLVED: "resolved",
    DISMISSED: "dismissed",
} as const satisfies Record<string, ConflictVmStatus>;

export const RESOLUTION_STRATEGY = {
    HOVER: "hover",
    REROUTE: "reroute",
    DIVERT_ALTITUDE: "divert_altitude",
    RETURN_TO_BASE: "return_to_base",
    SPEED_ADJUSTMENT: "speed_adjustment",
    ALTITUDE_CHANGE: "altitude_change",
    HOLD: "hold",
    AUTO_CLEARED: "auto_cleared",
} as const satisfies Record<string, ConflictVmResolutionStrategy>;

export const RESOLUTION_STRATEGIES = Object.values(
    RESOLUTION_STRATEGY
) as readonly ConflictVmResolutionStrategy[];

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

export const EMERGENCY_TYPES = [
    "battery_low",
    "battery_critical",
    "battery_rapid_discharge",
    "signal_weak",
    "signal_lost",
    "geofence_warning",
    "geofence_breach",
    "collision_aircraft",
    "collision_obstacle",
    "weather_wind",
    "weather_visibility",
    "motor_anomaly",
    "motor_failure",
    "gps_degraded",
    "gps_lost",
    "rid_emergency",
    "conformance_timeout",
] as const satisfies readonly EmergencyIncidentVmEmergencyType[];

export const INCIDENT_STATUS = {
    ACTIVE: "active",
    PENDING_CONFIRMATION: "pending_confirmation",
    EXECUTING: "executing",
    RESOLVED: "resolved",
    REJECTED: "rejected",
    ESCALATED: "escalated",
} as const satisfies Record<string, EmergencyIncidentVmStatus>;

export const INCIDENT_STATUSES = Object.values(
    INCIDENT_STATUS
) as readonly EmergencyIncidentVmStatus[];

export const CLOSED_INCIDENT_STATUSES: readonly EmergencyIncidentVmStatus[] = [
    INCIDENT_STATUS.RESOLVED,
    INCIDENT_STATUS.REJECTED,
] as const;

export const DEFAULT_INCIDENT_STATUS: EmergencyIncidentVmStatus = INCIDENT_STATUS.ACTIVE;

export const EMERGENCY_SEVERITY = {
    WARNING: "warning",
    CRITICAL: "critical",
    EMERGENCY: "emergency",
} as const satisfies Record<string, EmergencyIncidentVmSeverity>;

export const EMERGENCY_SEVERITIES = Object.values(
    EMERGENCY_SEVERITY
) as readonly EmergencyIncidentVmSeverity[];

export const OPERATION_MODE = {
    AUTO: "auto",
    SUPERVISED: "supervised",
} as const satisfies Record<string, OperationModeVmMode>;

export const DEFAULT_OPERATION_MODE: OperationModeVmMode = OPERATION_MODE.SUPERVISED;

export const RESPONSE_ACTION = {
    RTH: "RTH",
    LAND: "LAND",
    HOVER: "HOVER",
    DIVERT: "DIVERT",
    DESCEND: "DESCEND",
    CLIMB: "CLIMB",
    ESTOP: "ESTOP",
    NONE: "NONE",
} as const satisfies Record<string, EmergencyIncidentVmResponseAction>;

export const RESPONSE_ACTIONS = Object.values(
    RESPONSE_ACTION
) as readonly EmergencyIncidentVmResponseAction[];

export const ROOT_CAUSE = {
    EQUIPMENT: "equipment",
    WEATHER: "weather",
    PILOT_ERROR: "pilot_error",
    SOFTWARE: "software",
    EXTERNAL: "external",
    UNKNOWN: "unknown",
} as const satisfies Record<string, RootCauseVmRootCause>;

export const ROOT_CAUSES = Object.values(ROOT_CAUSE) as readonly RootCauseVmRootCause[];

export const VN_AUTHORITY_TIERS = [
    "cuc_tac_chien",
    "bo_tu_lenh_quan_khu",
    "bo_chqs_tinh",
    "urgent_rescue_exempt",
] as const satisfies readonly EmergencyIncidentVmVnAuthorityTier[];

export type VnAuthorityTier = (typeof VN_AUTHORITY_TIERS)[number];

export function isVnAuthorityTier(value: string): value is VnAuthorityTier {
    return (VN_AUTHORITY_TIERS as readonly string[]).includes(value);
}

export const INTERDICTION_ORDER_LEVELS = [
    "none",
    "permit_cancellation",
    "flight_suspension",
    "forced_landing",
] as const satisfies readonly EmergencyIncidentVmInterdictionOrderLevel[];

export type InterdictionOrderLevel = (typeof INTERDICTION_ORDER_LEVELS)[number];

export function isInterdictionOrderLevel(value: string): value is InterdictionOrderLevel {
    return (INTERDICTION_ORDER_LEVELS as readonly string[]).includes(value);
}

export const SCHEDULED_MANEUVER_STATUS = {
    ARMED: "ARMED",
    EXECUTING: "EXECUTING",
} as const;

export type ScheduledManeuverStatus =
    (typeof SCHEDULED_MANEUVER_STATUS)[keyof typeof SCHEDULED_MANEUVER_STATUS];

export const BENCHMARK_MODE = {
    BASELINE: "BASELINE",
    ACAS_ONLY: "ACAS_ONLY",
    TWO_LAYER_DETERMINISTIC: "TWO_LAYER_DETERMINISTIC",
    TWO_LAYER_HYBRID_AI: "TWO_LAYER_HYBRID_AI",
} as const satisfies Record<string, BenchmarkRunPostVmModesItem>;

export const BENCHMARK_MODES = Object.values(
    BENCHMARK_MODE
) as readonly BenchmarkRunPostVmModesItem[];

export const BENCHMARK_JOB_STATUSES = {
    RUNNING: "RUNNING",
    COMPLETED: "COMPLETED",
    CANCELLED: "CANCELLED",
    FAILED: "FAILED",
} as const satisfies Record<string, BenchmarkJobVmStatus>;

export const BENCHMARK_JOB_STATUS_OPTIONS = Object.values(
    BENCHMARK_JOB_STATUSES
) as readonly BenchmarkJobVmStatus[];

export const LIVE_ALERT_SEVERITY = {
    EMERGENCY: "EMERGENCY",
    CRITICAL: "CRITICAL",
    HIGH: "HIGH",
    WARNING: "WARNING",
    MEDIUM: "MEDIUM",
    LOW: "LOW",
    INFO: "INFO",
} as const;

export type LiveAlertSeverity = (typeof LIVE_ALERT_SEVERITY)[keyof typeof LIVE_ALERT_SEVERITY];
