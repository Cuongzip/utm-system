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
