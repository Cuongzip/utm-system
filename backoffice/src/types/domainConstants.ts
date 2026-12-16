import type {
    AirspaceZoneAuthorityVmPurpose,
    AirspaceZonePostVmReason,
    AirspaceZonePostVmRestriction,
    AirspaceZonePostVmStatus,
    AirspaceZonePostVmVerticalReference,
    AirspaceZonePostVmZoneType,
    DroneCommandPostVmCommandType,
    DronePutVmStatus,
    DroneVmMtowClass,
    DroneVmRegistrationAuthority,
    GetCommandsStatus,
    HubVmStatus,
    HubVmVertiportClass,
    OrganizationPostVmType,
    OrganizationPutVmStatus,
} from "@/generated/registry/model";
import type {
    GetDevicesConnectionStatus,
    TelemetryModePutVmMode,
} from "@/generated/telemetry-gateway/model";
import type {
    FeasibilityResultVmVerdict,
    FlightVmAirspaceEncounterCategory,
    FlightVmAuthorizationStatus,
    FlightVmConformanceStatus,
    FlightVmFlightType,
    FlightVmIdentificationTechnology,
    FlightVmLostC2LinkProcedure,
    FlightVmOperationCategory,
    FlightVmOperationalIntentState,
    FlightVmPopulationDensityClass,
    FlightVmSailLevel,
    FlightVmStatus,
    FlightVmVlosMode,
    MissionExecutePostVmExecutionMode,
    MissionPostVmScheduleType,
    MissionVmStatus,
    WaypointPostVmStopoverType,
    WaypointPostVmWaypointType,
} from "@/generated/flight-ops/model";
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
import type { GetSessionsStatus, InjectScenarioVmScenario } from "@/generated/simulation/model";

export const AIRSPACE_ZONE_TYPE = {
    NO_FLY_ZONE: "no_fly_zone",
    PROHIBITED: "prohibited",
    RESTRICTED: "restricted",
    CONTROLLED: "controlled",
    HUB_CORRIDOR: "hub_corridor",
    HUB_ZONE: "hub_zone",
    WARNING: "warning",
    TEMPORARY_RESTRICTION: "temporary_restriction",
    EMERGENCY_EXCLUSION: "emergency_exclusion",
} as const satisfies Record<string, AirspaceZonePostVmZoneType>;

export const AIRSPACE_ZONE_TYPES = Object.values(
    AIRSPACE_ZONE_TYPE
) as readonly AirspaceZonePostVmZoneType[];

export const DEFAULT_AIRSPACE_ZONE_TYPE: AirspaceZonePostVmZoneType =
    AIRSPACE_ZONE_TYPE.NO_FLY_ZONE;

export const AIRSPACE_ZONE_STATUS = {
    ACTIVE: "active",
    INACTIVE: "inactive",
} as const satisfies Record<string, AirspaceZonePostVmStatus>;

export const AIRSPACE_ZONE_STATUSES = Object.values(
    AIRSPACE_ZONE_STATUS
) as readonly AirspaceZonePostVmStatus[];

export const DEFAULT_AIRSPACE_ZONE_STATUS: AirspaceZonePostVmStatus = AIRSPACE_ZONE_STATUS.ACTIVE;

export const AIRSPACE_RESTRICTION = {
    PROHIBITED: "prohibited",
    REQ_AUTHORISATION: "req_authorisation",
    CONDITIONAL: "conditional",
    NO_RESTRICTION: "no_restriction",
} as const satisfies Record<string, AirspaceZonePostVmRestriction>;

export const AIRSPACE_RESTRICTIONS = Object.values(
    AIRSPACE_RESTRICTION
) as readonly AirspaceZonePostVmRestriction[];

export const AIRSPACE_REASON = {
    AIR_TRAFFIC: "air_traffic",
    SENSITIVE: "sensitive",
    PRIVACY: "privacy",
    POPULATION: "population",
    NATURE: "nature",
    NOISE: "noise",
    FOREIGN_TERRITORY: "foreign_territory",
    EMERGENCY: "emergency",
    OTHER: "other",
} as const satisfies Record<string, AirspaceZonePostVmReason>;

export const AIRSPACE_REASONS = Object.values(
    AIRSPACE_REASON
) as readonly AirspaceZonePostVmReason[];

export const VERTICAL_REFERENCE_TYPE = {
    AGL: "AGL",
    AMSL: "AMSL",
} as const satisfies Record<string, AirspaceZonePostVmVerticalReference>;

export const VERTICAL_REFERENCE_TYPES = Object.values(
    VERTICAL_REFERENCE_TYPE
) as readonly AirspaceZonePostVmVerticalReference[];

export const DEFAULT_VERTICAL_REFERENCE: AirspaceZonePostVmVerticalReference =
    VERTICAL_REFERENCE_TYPE.AGL;

export const AIRSPACE_AUTHORITY_PURPOSE = {
    AUTHORIZATION: "authorization",
    NOTIFICATION: "notification",
    INFORMATION: "information",
} as const satisfies Record<string, AirspaceZoneAuthorityVmPurpose>;

export const AIRSPACE_AUTHORITY_PURPOSES = Object.values(
    AIRSPACE_AUTHORITY_PURPOSE
) as readonly AirspaceZoneAuthorityVmPurpose[];

const DEFAULT_ED269_BY_ZONE_TYPE: Record<
    AirspaceZonePostVmZoneType,
    { restriction: AirspaceZonePostVmRestriction; reason: AirspaceZonePostVmReason }
> = {
    [AIRSPACE_ZONE_TYPE.NO_FLY_ZONE]: {
        restriction: AIRSPACE_RESTRICTION.PROHIBITED,
        reason: AIRSPACE_REASON.SENSITIVE,
    },
    [AIRSPACE_ZONE_TYPE.PROHIBITED]: {
        restriction: AIRSPACE_RESTRICTION.PROHIBITED,
        reason: AIRSPACE_REASON.SENSITIVE,
    },
    [AIRSPACE_ZONE_TYPE.EMERGENCY_EXCLUSION]: {
        restriction: AIRSPACE_RESTRICTION.PROHIBITED,
        reason: AIRSPACE_REASON.EMERGENCY,
    },
    [AIRSPACE_ZONE_TYPE.RESTRICTED]: {
        restriction: AIRSPACE_RESTRICTION.REQ_AUTHORISATION,
        reason: AIRSPACE_REASON.OTHER,
    },
    [AIRSPACE_ZONE_TYPE.TEMPORARY_RESTRICTION]: {
        restriction: AIRSPACE_RESTRICTION.REQ_AUTHORISATION,
        reason: AIRSPACE_REASON.OTHER,
    },
    [AIRSPACE_ZONE_TYPE.CONTROLLED]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.AIR_TRAFFIC,
    },
    [AIRSPACE_ZONE_TYPE.HUB_CORRIDOR]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.AIR_TRAFFIC,
    },
    [AIRSPACE_ZONE_TYPE.HUB_ZONE]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.AIR_TRAFFIC,
    },
    [AIRSPACE_ZONE_TYPE.WARNING]: {
        restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
        reason: AIRSPACE_REASON.OTHER,
    },
};

export function getDefaultEd269ForZoneType(zoneType: AirspaceZonePostVmZoneType): {
    restriction: AirspaceZonePostVmRestriction;
    reason: AirspaceZonePostVmReason;
} {
    return DEFAULT_ED269_BY_ZONE_TYPE[zoneType];
}

export const AIRSPACE_ZONE_TYPE_LABELS: Record<AirspaceZonePostVmZoneType, string> = {
    [AIRSPACE_ZONE_TYPE.NO_FLY_ZONE]: "No-Fly Zone (NFZ)",
    [AIRSPACE_ZONE_TYPE.PROHIBITED]: "Prohibited Airspace",
    [AIRSPACE_ZONE_TYPE.RESTRICTED]: "Restricted Airspace",
    [AIRSPACE_ZONE_TYPE.CONTROLLED]: "Controlled Airspace",
    [AIRSPACE_ZONE_TYPE.HUB_CORRIDOR]: "Hub Corridor",
    [AIRSPACE_ZONE_TYPE.HUB_ZONE]: "Hub Zone",
    [AIRSPACE_ZONE_TYPE.WARNING]: "Advisory / Warning",
    [AIRSPACE_ZONE_TYPE.TEMPORARY_RESTRICTION]: "Temporary Restriction",
    [AIRSPACE_ZONE_TYPE.EMERGENCY_EXCLUSION]: "Emergency Exclusion",
};

export const AIRSPACE_ZONE_STATUS_LABELS: Record<AirspaceZonePostVmStatus, string> = {
    [AIRSPACE_ZONE_STATUS.ACTIVE]: "Active",
    [AIRSPACE_ZONE_STATUS.INACTIVE]: "Inactive",
};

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

export const DEVICE_CONNECTION_STATUSES = [
    "offline",
    "online",
    "connecting",
] as const satisfies readonly GetDevicesConnectionStatus[];

export const ONLINE_DEVICE_STATUS: GetDevicesConnectionStatus = "online";
export const OFFLINE_DEVICE_STATUS: GetDevicesConnectionStatus = "offline";

export const TELEMETRY_MODES = [
    "idle",
    "normal",
    "enhanced",
    "emergency",
] as const satisfies readonly TelemetryModePutVmMode[];

export const OEM_API_KEY_SCOPES = ["telemetry:write", "drone:register", "status:read"] as const;
export type OemApiKeyScope = (typeof OEM_API_KEY_SCOPES)[number];

export const DRONE_PHYSICS_DEFAULTS = {
    batteryCapacityWh: 400,
    maxPayload: 2.5,
    hoverPowerW: 350,
    cruisePowerW: 280,
    cruiseSpeedMs: 15,
    batteryHealthPct: 100,
    windToleranceMs: 12,
} as const;

export const DRONE_STATUS = {
    AVAILABLE: "available",
    IN_FLIGHT: "in_flight",
    MAINTENANCE: "maintenance",
    CHARGING: "charging",
    OFFLINE: "offline",
    RETIRED: "retired",
} as const satisfies Record<string, DronePutVmStatus>;

export const DRONE_STATUSES = Object.values(DRONE_STATUS) as readonly DronePutVmStatus[];

export const DEFAULT_DRONE_STATUS: DronePutVmStatus = DRONE_STATUS.AVAILABLE;

export const MTOW_CLASSES = [
    "MICRO_UNDER_250G",
    "LIGHT_250G_2KG",
    "MEDIUM_2KG_25KG",
    "HEAVY_25KG_150KG",
    "LARGE_OVER_150KG",
] as const satisfies readonly DroneVmMtowClass[];

export type MtowClass = (typeof MTOW_CLASSES)[number];

export function isMtowClass(value: unknown): value is MtowClass {
    return typeof value === "string" && (MTOW_CLASSES as readonly string[]).includes(value);
}

export const REGISTRATION_AUTHORITIES = [
    "CUC_A05",
    "PROVINCIAL_POLICE",
    "COMMUNE_POLICE",
    "MND_EXEMPT",
    "MPS_EXEMPT",
    "FOREIGN_CAA",
] as const satisfies readonly DroneVmRegistrationAuthority[];

export type RegistrationAuthority = (typeof REGISTRATION_AUTHORITIES)[number];

export function isRegistrationAuthority(value: unknown): value is RegistrationAuthority {
    return (
        typeof value === "string" && (REGISTRATION_AUTHORITIES as readonly string[]).includes(value)
    );
}

export const COMMAND_STATUS = {
    PENDING: "pending",
    SENT: "sent",
    ACKNOWLEDGED: "acknowledged",
    EXECUTING: "executing",
    COMPLETED: "completed",
    FAILED: "failed",
    CANCELLED: "cancelled",
} as const satisfies Record<string, GetCommandsStatus>;

export const IN_PROGRESS_COMMAND_STATUSES: readonly string[] = [
    COMMAND_STATUS.PENDING,
    COMMAND_STATUS.SENT,
    COMMAND_STATUS.ACKNOWLEDGED,
    COMMAND_STATUS.EXECUTING,
] as const;

export const COMMAND_TYPE = {
    TAKEOFF: "takeoff",
    LAND: "land",
    RTL: "rtl",
    EMERGENCY_STOP: "emergency_stop",
    PAUSE: "pause",
    HOVER: "hover",
    RESUME: "resume",
    GOTO: "goto",
    SET_ALTITUDE: "set_altitude",
    UPDATE_MISSION: "update_mission",
    SET_HOME: "set_home",
    CONFIGURE: "configure",
} as const satisfies Record<string, DroneCommandPostVmCommandType>;

export const DEFAULT_COMMAND_STATUS: GetCommandsStatus = COMMAND_STATUS.PENDING;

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

export const REBALANCING_STATUS = {
    PENDING: "pending",
    APPROVED: "approved",
    IN_PROGRESS: "in_progress",
    COMPLETED: "completed",
    CANCELLED: "cancelled",
    FAILED: "failed",
} as const;

export const FLIGHT_STATUS = {
    PLANNED: "planned",
    SCHEDULED: "scheduled",
    AUTHORIZED: "authorized",
    ACTIVE: "active",
    COMPLETED: "completed",
    DIVERTED: "diverted",
    EMERGENCY_LANDING: "emergency_landing",
    CANCELLED: "cancelled",
} as const satisfies Record<string, FlightVmStatus>;

export const FLIGHT_STATUSES = Object.values(FLIGHT_STATUS) as readonly FlightVmStatus[];

export const FLIGHT_AUTHORIZATION_STATUS = {
    PENDING: "pending",
    APPROVED: "approved",
    REJECTED: "rejected",
} as const satisfies Record<string, FlightVmAuthorizationStatus>;

export const FLIGHT_TYPE = {
    DELIVERY: "delivery",
    INSPECTION: "inspection",
    SURVEILLANCE: "surveillance",
    TRAINING: "training",
    TEST: "test",
    REPOSITIONING: "repositioning",
    EMERGENCY: "emergency",
    SURVEY: "survey",
} as const satisfies Record<string, FlightVmFlightType>;

export const OPERATION_CATEGORY = {
    OPEN: "open",
    SPECIFIC: "specific",
    CERTIFIED: "certified",
} as const satisfies Record<string, FlightVmOperationCategory>;

export const VLOS_MODE = {
    VLOS: "vlos",
    EVLOS: "evlos",
    BVLOS: "bvlos",
} as const satisfies Record<string, FlightVmVlosMode>;

export const LOST_C2_LINK_PROCEDURE = {
    RETURN_TO_HOME: "return_to_home",
    HOVER_AND_WAIT: "hover_and_wait",
    LAND_IMMEDIATELY: "land_immediately",
    CONTINUE_MISSION: "continue_mission",
    DIVERT_TO_ALTERNATE: "divert_to_alternate",
} as const satisfies Record<string, FlightVmLostC2LinkProcedure>;

export const IDENTIFICATION_TECHNOLOGY = {
    NETWORK_REMOTE_ID: "network_remote_id",
    DIRECT_REMOTE_ID: "direct_remote_id",
    DUAL_REMOTE_ID: "dual_remote_id",
    NONE: "none",
} as const satisfies Record<string, FlightVmIdentificationTechnology>;

export const OPERATIONAL_INTENT_STATE = {
    PLANNED: "planned",
    ACCEPTED: "accepted",
    ACTIVATED: "activated",
    NONCONFORMING: "nonconforming",
    CONTINGENT: "contingent",
    ENDED: "ended",
} as const satisfies Record<string, FlightVmOperationalIntentState>;

export const POPULATION_DENSITY_CLASS = {
    CONTROLLED_GROUND_AREA: "controlled_ground_area",
    SPARSE_UNDER_5: "sparse_under_5",
    RURAL_UNDER_50: "rural_under_50",
    SUBURBAN_UNDER_500: "suburban_under_500",
    URBAN_UNDER_5000: "urban_under_5000",
    DENSE_URBAN_UNDER_50000: "dense_urban_under_50000",
    GATHERING_OVER_50000: "gathering_over_50000",
} as const satisfies Record<string, FlightVmPopulationDensityClass>;

export const AIRSPACE_ENCOUNTER_CATEGORY = {
    AEC_1: "aec_1",
    AEC_2: "aec_2",
    AEC_3: "aec_3",
    AEC_4: "aec_4",
    AEC_5: "aec_5",
    AEC_6: "aec_6",
    AEC_7: "aec_7",
    AEC_8: "aec_8",
    AEC_9: "aec_9",
    AEC_10: "aec_10",
    AEC_11: "aec_11",
    AEC_12: "aec_12",
} as const satisfies Record<string, FlightVmAirspaceEncounterCategory>;

export const SAIL_LEVEL = {
    SAIL_I: "sail_i",
    SAIL_II: "sail_ii",
    SAIL_III: "sail_iii",
    SAIL_IV: "sail_iv",
    SAIL_V: "sail_v",
    SAIL_VI: "sail_vi",
    CERTIFIED: "certified",
} as const satisfies Record<string, FlightVmSailLevel>;

export const EDITABLE_FLIGHT_STATUSES: readonly FlightVmStatus[] = [
    FLIGHT_STATUS.PLANNED,
    FLIGHT_STATUS.SCHEDULED,
    FLIGHT_STATUS.AUTHORIZED,
] as const;

export const ACTIVE_FLIGHT_STATUSES: readonly FlightVmStatus[] = [
    FLIGHT_STATUS.ACTIVE,
    FLIGHT_STATUS.DIVERTED,
] as const;

export const CONTROLLABLE_FLIGHT_STATUSES: readonly FlightVmStatus[] = [
    FLIGHT_STATUS.ACTIVE,
    FLIGHT_STATUS.DIVERTED,
    FLIGHT_STATUS.AUTHORIZED,
] as const;

export const DEFAULT_FLIGHT_STATUS: FlightVmStatus = FLIGHT_STATUS.PLANNED;

export const CONFORMANCE_STATUS = {
    CONFORMANT: "conformant",
    NON_CONFORMING: "non_conforming",
    CONTINGENT: "contingent",
    UNKNOWN: "unknown",
} as const satisfies Record<string, FlightVmConformanceStatus>;

export const FEASIBILITY_VERDICT = {
    GO: "go",
    MARGINAL: "marginal",
    NO_GO: "no_go",
} as const satisfies Record<string, FeasibilityResultVmVerdict>;

export const HUB_AIRSPACE_DEFAULTS = {
    maxSimultaneousDrones: 10,
    airspaceFloor: 0,
    airspaceCeiling: 120,
    airspaceRadius: 1500,
    altitudeMsl: 12.5,
} as const;

export const HUB_STATUS = {
    ACTIVE: "active",
    MAINTENANCE: "maintenance",
    INACTIVE: "inactive",
} as const satisfies Record<string, HubVmStatus>;

export const HUB_STATUSES = Object.values(HUB_STATUS) as readonly HubVmStatus[];

export const ACTIVE_HUB_STATUS: HubVmStatus = HUB_STATUS.ACTIVE;

export const VERTIPORT_CLASSES = [
    "GENERAL_AVIATION",
    "TRANSPORT",
    "HOSPITAL",
    "EVTOL_VERTIPORT",
    "CARGO_UAS",
] as const satisfies readonly HubVmVertiportClass[];

export type VertiportClass = (typeof VERTIPORT_CLASSES)[number];

export function isVertiportClass(value: unknown): value is VertiportClass {
    return typeof value === "string" && (VERTIPORT_CLASSES as readonly string[]).includes(value);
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

export const WAYPOINT_ACTION_TYPE = {
    TAKEOFF: "takeoff",
    FLY_THROUGH: "fly_through",
    HOVER: "hover",
    PHOTO: "photo",
    START_VIDEO: "start_video",
    STOP_VIDEO: "stop_video",
    ROTATE_GIMBAL: "rotate_gimbal",
    WINCH_DROP: "winch_drop",
    PAYLOAD_PICKUP: "payload_pickup",
    PAYLOAD_DROP: "payload_drop",
    SOUND_ALERT: "sound_alert",
    LAND: "land",
} as const;

export type WaypointActionType = (typeof WAYPOINT_ACTION_TYPE)[keyof typeof WAYPOINT_ACTION_TYPE];

export const DEFAULT_WAYPOINT_ACTION: WaypointActionType = WAYPOINT_ACTION_TYPE.FLY_THROUGH;

export const MISSION_SCHEDULE_TYPE = {
    IMMEDIATE: "immediate",
    SCHEDULED: "scheduled",
} as const satisfies Record<string, MissionPostVmScheduleType>;

export const DEFAULT_MISSION_SCHEDULE_TYPE: MissionPostVmScheduleType =
    MISSION_SCHEDULE_TYPE.IMMEDIATE;

export const MISSION_STATUS = {
    DRAFT: "draft",
    READY: "ready",
    SCHEDULED: "scheduled",
    EXECUTING: "executing",
    PAUSED: "paused",
    COMPLETED: "completed",
    ABORTED: "aborted",
    CANCELLED: "cancelled",
    FAILED: "failed",
} as const satisfies Record<string, MissionVmStatus>;

export const MISSION_STATUSES = Object.values(MISSION_STATUS) as readonly MissionVmStatus[];

export const DEFAULT_MISSION_STATUS: MissionVmStatus = MISSION_STATUS.DRAFT;

export const EXECUTABLE_MISSION_STATUSES: ReadonlySet<string> = new Set<MissionVmStatus>([
    MISSION_STATUS.DRAFT,
    MISSION_STATUS.READY,
    MISSION_STATUS.SCHEDULED,
    MISSION_STATUS.COMPLETED,
    MISSION_STATUS.ABORTED,
    MISSION_STATUS.FAILED,
]);

export const WAYPOINT_TYPE = {
    COORDINATE: "coordinate",
    HUB: "hub",
} as const satisfies Record<string, WaypointPostVmWaypointType>;

export const STOPOVER_TYPE = {
    NONE: "none",
    RECHARGE: "recharge",
    BATTERY_SWAP: "battery_swap",
    RELAY_HANDOFF: "relay_handoff",
    PAYLOAD_DROPOFF: "payload_dropoff",
    PAYLOAD_PICKUP: "payload_pickup",
} as const satisfies Record<string, WaypointPostVmStopoverType>;

export const STOPOVER_DEFAULT_GROUND_TIME: Record<WaypointPostVmStopoverType, number> = {
    none: 0,
    recharge: 30,
    battery_swap: 10,
    relay_handoff: 10,
    payload_dropoff: 5,
    payload_pickup: 5,
};

export const EXECUTION_MODE = {
    SAME_DRONE_SEQUENTIAL: "same_drone_sequential",
    MULTI_DRONE_RELAY: "multi_drone_relay",
} as const satisfies Record<string, MissionExecutePostVmExecutionMode>;

export const EXECUTION_MODES = Object.values(
    EXECUTION_MODE
) as readonly MissionExecutePostVmExecutionMode[];

export const MISSION_EXECUTION_STATUS = {
    PENDING: "pending",
    IN_PROGRESS: "in_progress",
    PAUSED: "paused",
    COMPLETED: "completed",
    ABORTED: "aborted",
    FAILED: "failed",
} as const;

const ORGANIZATION_TYPE = {
    OPERATOR: "operator",
    PARTNER: "partner",
    REGULATORY: "regulatory",
    SERVICE_PROVIDER: "service_provider",
    AUTHORITY: "authority",
    ENTERPRISE: "enterprise",
} as const satisfies Record<string, OrganizationPostVmType>;

export const ORGANIZATION_TYPES = Object.values(
    ORGANIZATION_TYPE
) as readonly OrganizationPostVmType[];

export const DEFAULT_ORGANIZATION_TYPE: OrganizationPostVmType = ORGANIZATION_TYPE.OPERATOR;

export const ORGANIZATION_STATUS = {
    ACTIVE: "active",
    SUSPENDED: "suspended",
    INACTIVE: "inactive",
    PENDING: "pending",
    PENDING_VERIFICATION: "pending_verification",
} as const satisfies Record<string, OrganizationPutVmStatus>;

export const ORGANIZATION_STATUSES = Object.values(
    ORGANIZATION_STATUS
) as readonly OrganizationPutVmStatus[];

export const DEFAULT_ORGANIZATION_STATUS: OrganizationPutVmStatus = ORGANIZATION_STATUS.ACTIVE;

export const SIMULATION_STATUS = {
    RUNNING: "running",
    PAUSED: "paused",
    STOPPED: "stopped",
    COMPLETED: "completed",
} as const satisfies Record<string, GetSessionsStatus>;

export const SIMULATION_SESSION_STATUSES = Object.values(
    SIMULATION_STATUS
) as readonly GetSessionsStatus[];

export const DEFAULT_SIMULATION_STATUS: GetSessionsStatus = SIMULATION_STATUS.RUNNING;

export const SIMULATION_SCENARIO = {
    GPS_FAILURE: "gps_failure",
    BATTERY_DRAIN: "battery_drain",
    C2_LOST: "c2_lost",
    MOTOR_FAILURE: "motor_failure",
    GEOFENCE_BREACH: "geofence_breach",
} as const satisfies Record<string, InjectScenarioVmScenario>;

export const NOTAM_CLASSES = ["UAS_TFR", "FDC_TFR", "FDC", "NOTAM_D", "INTERNATIONAL"] as const;

export type NotamClass = (typeof NOTAM_CLASSES)[number];

export function isNotamClass(value: unknown): value is NotamClass {
    return typeof value === "string" && (NOTAM_CLASSES as readonly string[]).includes(value);
}
