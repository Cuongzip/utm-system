import type zod from "zod";
import type {
    createDroneBody,
    updateDroneBody,
    getDroneByIdResponse,
    getDronesResponse,
    getDronesQueryParams,
} from "@/generated/drone";

export const DRONE_PHYSICS_DEFAULTS = {
    batteryCapacityWh: 400,
    maxPayload: 2.5,
    hoverPowerW: 350,
    cruisePowerW: 280,
    cruiseSpeedMs: 15,
    batteryHealthPct: 100,
    windToleranceMs: 12,
} as const;

export type CreateDronePayload = zod.infer<typeof createDroneBody>;
export type UpdateDronePayload = zod.infer<typeof updateDroneBody>;
export type DroneQueryParams = zod.infer<typeof getDronesQueryParams>;

type DroneStatus = NonNullable<zod.infer<typeof updateDroneBody>["status"]>;

export const DRONE_STATUS = {
    AVAILABLE: "available",
    IN_FLIGHT: "in_flight",
    MAINTENANCE: "maintenance",
    CHARGING: "charging",
    OFFLINE: "offline",
    RETIRED: "retired",
} as const satisfies Record<string, DroneStatus>;

export const DRONE_STATUSES = Object.values(DRONE_STATUS) as readonly DroneStatus[];

export const DEFAULT_DRONE_STATUS: DroneStatus = DRONE_STATUS.AVAILABLE;

export const MTOW_CLASSES = [
    "MICRO_UNDER_250G",
    "LIGHT_250G_2KG",
    "MEDIUM_2KG_25KG",
    "HEAVY_25KG_150KG",
    "LARGE_OVER_150KG",
] as const;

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
] as const;

export type RegistrationAuthority = (typeof REGISTRATION_AUTHORITIES)[number];

export function isRegistrationAuthority(value: unknown): value is RegistrationAuthority {
    return (
        typeof value === "string" && (REGISTRATION_AUTHORITIES as readonly string[]).includes(value)
    );
}

export type DroneFormPayload = CreateDronePayload & Partial<Pick<UpdateDronePayload, "status">>;

export type Drone = NonNullable<zod.infer<typeof getDroneByIdResponse>> & {
    id: string;
};

export type DroneListResponse = Omit<NonNullable<zod.infer<typeof getDronesResponse>>, "items"> & {
    items?: Drone[];
};
