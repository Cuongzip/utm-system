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
