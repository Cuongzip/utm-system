const SYSTEM_KEYCLOAK_ROLES = new Set(["offline_access", "uma_authorization"]);

export const STANDARD_ROLES = ["admin", "atc", "hub_operator", "pilot"] as const;
export type StandardRole = (typeof STANDARD_ROLES)[number];

const STANDARD_ROLE_SET = new Set<string>(STANDARD_ROLES);
const ROLE_PRIORITY: readonly StandardRole[] = ["admin", "atc", "hub_operator", "pilot"];

export const CAPABILITY_ROLES = {
    canManageOrganizations: ["admin"],
    canCreateHub: ["admin"],
    canEditHub: ["admin", "hub_operator"],
    canDeleteHub: ["admin"],
    canCreateDrone: ["admin", "hub_operator", "pilot"],
    canEditDrone: ["admin", "hub_operator", "pilot"],
    canDeleteDrone: ["admin"],
    canTransferDroneHub: ["admin", "hub_operator"],
    canCreateAirspaceZone: ["admin", "atc"],
    canEditAirspaceZone: ["admin", "atc"],
    canDeleteAirspaceZone: ["admin"],
    canCreateFlight: ["admin", "hub_operator", "pilot"],
    canAuthorizeFlight: ["admin", "atc"],
    canManageMissions: ["admin", "hub_operator", "pilot"],
    canManageFleet: ["admin", "hub_operator"],
    canManageRebalancing: ["admin", "atc", "hub_operator"],
    canResolveConflict: ["admin", "atc", "hub_operator"],
    canAcknowledgeAlert: ["admin", "atc", "hub_operator"],
    canConfirmEmergency: ["admin", "atc", "pilot"],
    canManageEmergencyProtocols: ["admin", "atc"],
    canManageApiKeys: ["admin"],
    canRunSimulation: ["admin", "hub_operator", "pilot"],
    canRunBenchmark: ["admin", "atc", "hub_operator"],
    canUseForesight: ["admin", "atc", "hub_operator", "pilot"],
    canAccessWeatherAndAi: ["admin", "atc", "hub_operator", "pilot"],
} as const satisfies Record<string, readonly StandardRole[]>;

export type CapabilityKey = keyof typeof CAPABILITY_ROLES;
export type CapabilityMap = Record<CapabilityKey, boolean>;

function getOperationalRoles(roles?: string[] | null): string[] {
    if (!roles || roles.length === 0) return [];
    return roles
        .map((r) => r.trim().toLowerCase())
        .filter(
            (r) => r.length > 0 && !SYSTEM_KEYCLOAK_ROLES.has(r) && !r.startsWith("default-roles-")
        );
}

export function extractCanonicalRoles(roles?: string[] | null): StandardRole[] {
    const operational = new Set(getOperationalRoles(roles));
    return ROLE_PRIORITY.filter((role) => operational.has(role));
}

export function deriveCapabilitiesFromRoles(roles?: string[] | null): CapabilityMap {
    const canonical = new Set<StandardRole>(extractCanonicalRoles(roles));
    const resolved = {} as CapabilityMap;
    for (const key of Object.keys(CAPABILITY_ROLES) as CapabilityKey[]) {
        const allowedRoles: readonly StandardRole[] = CAPABILITY_ROLES[key];
        resolved[key] = allowedRoles.some((role) => canonical.has(role));
    }
    return resolved;
}

export function isStandardRole(role: string): role is StandardRole {
    return STANDARD_ROLE_SET.has(role.trim().toLowerCase());
}

export function getPrimaryDisplayRole(roles?: string[] | null): string {
    const operational = getOperationalRoles(roles);
    if (operational.length === 0) return "USER";

    for (const preferred of ROLE_PRIORITY) {
        if (operational.includes(preferred)) {
            return preferred.replace(/_/g, " ").toUpperCase();
        }
    }

    return operational[0].replace(/_/g, " ").toUpperCase();
}

export function hasAnyRole(
    roles: string[] | null | undefined,
    allowedRoles: readonly string[]
): boolean {
    const operational = getOperationalRoles(roles);
    if (operational.length === 0) return false;
    const allowedSet = new Set(allowedRoles.map((r) => r.toLowerCase()));
    return operational.some((r) => allowedSet.has(r));
}
