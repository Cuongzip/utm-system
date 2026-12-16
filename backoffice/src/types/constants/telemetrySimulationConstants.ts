import type {
    GetDevicesConnectionStatus,
    TelemetryModePutVmMode,
} from "@/generated/telemetry-gateway/model";
import type { GetSessionsStatus, InjectScenarioVmScenario } from "@/generated/simulation/model";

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
