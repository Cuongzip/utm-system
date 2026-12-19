import {
    CAPABILITY_ROLES,
    STANDARD_ROLES,
    type CapabilityKey,
    type StandardRole,
} from "@/utils/auth/rbac";

export type QuickstartStepKey =
    | "signInClearance"
    | "verifyRegistry"
    | "planMission"
    | "submitApproveFlight"
    | "monitorTelemetrySafety"
    | "replayDossier";

export interface QuickstartStepSpec {
    readonly number: string;
    readonly key: QuickstartStepKey;
    readonly href: string;
    readonly secondaryHrefs: readonly string[];
    readonly roles: readonly StandardRole[];
}

export const QUICKSTART_STEPS: readonly QuickstartStepSpec[] = [
    {
        number: "01",
        key: "signInClearance",
        href: "/dashboard/settings",
        secondaryHrefs: [],
        roles: ["admin", "atc", "hub_operator", "pilot"],
    },
    {
        number: "02",
        key: "verifyRegistry",
        href: "/dashboard/hubs",
        secondaryHrefs: ["/dashboard/drones", "/dashboard/airspace", "/dashboard/simulation"],
        roles: ["admin", "hub_operator", "atc"],
    },
    {
        number: "03",
        key: "planMission",
        href: "/dashboard/missions/new",
        secondaryHrefs: [],
        roles: ["admin", "hub_operator", "pilot"],
    },
    {
        number: "04",
        key: "submitApproveFlight",
        href: "/dashboard/flights/new",
        secondaryHrefs: ["/dashboard/flights"],
        roles: ["pilot", "hub_operator", "atc"],
    },
    {
        number: "05",
        key: "monitorTelemetrySafety",
        href: "/dashboard",
        secondaryHrefs: ["/dashboard/control-center"],
        roles: ["admin", "atc", "hub_operator", "pilot"],
    },
    {
        number: "06",
        key: "replayDossier",
        href: "/dashboard/flights",
        secondaryHrefs: [],
        roles: ["admin", "atc", "hub_operator", "pilot"],
    },
];

export interface RoleProfileSpec {
    readonly role: StandardRole;
    readonly handoffOrder: number;
    readonly primaryRoutes: readonly string[];
    readonly demoUsername: string | null;
}

export const ROLE_PROFILES: readonly RoleProfileSpec[] = [
    {
        role: "admin",
        handoffOrder: 1,
        primaryRoutes: ["/dashboard/organizations", "/dashboard/hubs", "/dashboard/developer"],
        demoUsername: "admin",
    },
    {
        role: "hub_operator",
        handoffOrder: 2,
        primaryRoutes: ["/dashboard/hubs", "/dashboard/fleet", "/dashboard/connectivity"],
        demoUsername: null,
    },
    {
        role: "pilot",
        handoffOrder: 3,
        primaryRoutes: [
            "/dashboard/missions/new",
            "/dashboard/flights",
            "/dashboard/control-center",
        ],
        demoUsername: "pilot_nam",
    },
    {
        role: "atc",
        handoffOrder: 4,
        primaryRoutes: ["/dashboard/flights", "/dashboard/airspace", "/dashboard/conflicts"],
        demoUsername: "atc_hanoi",
    },
];

export type CapabilityAccessLevel = "full" | "scoped" | "read" | "none";

export type CapabilityRowId =
    | "organizations"
    | "hubs"
    | "drones"
    | "airspace"
    | "fleet"
    | "missions"
    | "flightsCreate"
    | "flightsAuthorize"
    | "conflicts"
    | "emergency"
    | "simulation"
    | "developer";

interface CapabilityRowConfig {
    readonly id: CapabilityRowId;
    readonly fullCapability: CapabilityKey;
    readonly scopedCapability?: CapabilityKey;
    readonly readRoles?: readonly StandardRole[];
}

const CAPABILITY_ROW_CONFIGS: readonly CapabilityRowConfig[] = [
    {
        id: "organizations",
        fullCapability: "canManageOrganizations",
        readRoles: ["atc", "hub_operator", "pilot"],
    },
    {
        id: "hubs",
        fullCapability: "canCreateHub",
        scopedCapability: "canEditHub",
        readRoles: ["atc", "pilot"],
    },
    {
        id: "drones",
        fullCapability: "canDeleteDrone",
        scopedCapability: "canCreateDrone",
        readRoles: ["atc"],
    },
    {
        id: "airspace",
        fullCapability: "canDeleteAirspaceZone",
        scopedCapability: "canCreateAirspaceZone",
        readRoles: ["hub_operator", "pilot"],
    },
    {
        id: "fleet",
        fullCapability: "canManageFleet",
        readRoles: [],
    },
    {
        id: "missions",
        fullCapability: "canManageMissions",
        readRoles: ["atc"],
    },
    {
        id: "flightsCreate",
        fullCapability: "canCreateFlight",
        readRoles: ["atc"],
    },
    {
        id: "flightsAuthorize",
        fullCapability: "canAuthorizeFlight",
        readRoles: [],
    },
    {
        id: "conflicts",
        fullCapability: "canResolveConflict",
        readRoles: ["pilot"],
    },
    {
        id: "emergency",
        fullCapability: "canManageEmergencyProtocols",
        scopedCapability: "canConfirmEmergency",
        readRoles: ["hub_operator"],
    },
    {
        id: "simulation",
        fullCapability: "canRunSimulation",
        scopedCapability: "canRunBenchmark",
        readRoles: [],
    },
    {
        id: "developer",
        fullCapability: "canManageApiKeys",
        readRoles: [],
    },
];

function hasRoleCapability(role: StandardRole, capability: CapabilityKey): boolean {
    const allowed: readonly StandardRole[] = CAPABILITY_ROLES[capability];
    return allowed.includes(role);
}

function resolveAccessLevel(role: StandardRole, cfg: CapabilityRowConfig): CapabilityAccessLevel {
    if (hasRoleCapability(role, cfg.fullCapability)) {
        return "full";
    }
    if (cfg.scopedCapability && hasRoleCapability(role, cfg.scopedCapability)) {
        return "scoped";
    }
    if (cfg.readRoles?.includes(role)) {
        return "read";
    }
    return "none";
}

export interface CapabilityMatrixRow {
    readonly id: CapabilityRowId;
    readonly accessByRole: Record<StandardRole, CapabilityAccessLevel>;
}

export const CAPABILITY_MATRIX_ROWS: readonly CapabilityMatrixRow[] = CAPABILITY_ROW_CONFIGS.map(
    (cfg) => {
        const accessByRole = {} as Record<StandardRole, CapabilityAccessLevel>;
        for (const role of STANDARD_ROLES) {
            accessByRole[role] = resolveAccessLevel(role, cfg);
        }
        return {
            id: cfg.id,
            accessByRole,
        };
    }
);

export type MapControlKey =
    "pan" | "zoom" | "orbitTilt" | "selectEntity" | "modeSwitch" | "compassTilt" | "basemapReset";

export const MAP_CONTROL_KEYS: readonly MapControlKey[] = [
    "pan",
    "zoom",
    "orbitTilt",
    "selectEntity",
    "modeSwitch",
    "compassTilt",
    "basemapReset",
];

export const COMPACT_MAP_CONTROL_KEYS = [
    "pan",
    "zoom",
    "orbitTilt",
    "selectEntity",
    "modeSwitch",
] as const satisfies readonly MapControlKey[];
