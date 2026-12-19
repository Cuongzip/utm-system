import type { enGuideCoreAndRoles } from "@/i18n/messages/en/guide/coreAndRoles";
import type { StandardRole } from "@/utils/auth/rbac";

export const GUIDE_GROUP_IDS = [
    "gettingStarted",
    "infrastructure",
    "mapAirspace",
    "flightOps",
    "safetySim",
] as const;

export type GuideGroupId = (typeof GUIDE_GROUP_IDS)[number];

export const GUIDE_TOPIC_SLUGS = [
    "quickstart",
    "roles",
    "organizations",
    "hubs",
    "drones",
    "connectivity",
    "map-controls",
    "airspace",
    "weather",
    "missions",
    "flights",
    "fleet",
    "control-center",
    "conflicts",
    "emergency",
    "simulation",
] as const;

export type GuideTopicSlug = (typeof GUIDE_TOPIC_SLUGS)[number];

export type GuideTocItemKey = keyof typeof enGuideCoreAndRoles.toc.items;
export type GuideRelatedRouteKey = keyof typeof enGuideCoreAndRoles.toc.routes;

export interface GuideGroupSpec {
    readonly id: GuideGroupId;
    readonly topics: readonly GuideTopicSlug[];
}

export interface GuideTocSpec {
    readonly id: string;
    readonly itemKey: GuideTocItemKey;
    readonly level: 2 | 3;
}

export interface GuideRelatedRouteSpec {
    readonly href: string;
    readonly routeKey: GuideRelatedRouteKey;
}

export interface GuideTopicSpec {
    readonly slug: GuideTopicSlug;
    readonly groupId: GuideGroupId;
    readonly metaTitle: string;
    readonly roles: readonly StandardRole[];
    readonly tocItems: readonly GuideTocSpec[];
    readonly relatedRoutes: readonly GuideRelatedRouteSpec[];
}

export const GUIDE_GROUPS: readonly GuideGroupSpec[] = [
    { id: "gettingStarted", topics: ["quickstart", "roles"] },
    { id: "infrastructure", topics: ["organizations", "hubs", "drones", "connectivity"] },
    { id: "mapAirspace", topics: ["map-controls", "airspace", "weather"] },
    { id: "flightOps", topics: ["missions", "flights", "fleet"] },
    { id: "safetySim", topics: ["control-center", "conflicts", "emergency", "simulation"] },
];

export const GUIDE_TOPICS: Record<GuideTopicSlug, GuideTopicSpec> = {
    quickstart: {
        slug: "quickstart",
        groupId: "gettingStarted",
        metaTitle: "Operations Manual",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        tocItems: [
            { id: "qs-workflow", itemKey: "qsWorkflow", level: 2 },
            { id: "qs-howto", itemKey: "qsHowto", level: 2 },
            { id: "qs-steps", itemKey: "qsSteps", level: 2 },
            { id: "qs-checklist", itemKey: "qsChecklist", level: 2 },
        ],
        relatedRoutes: [
            { href: "/dashboard", routeKey: "dashboard" },
            { href: "/dashboard/missions/new", routeKey: "newMission" },
            { href: "/dashboard/flights", routeKey: "flights" },
        ],
    },
    roles: {
        slug: "roles",
        groupId: "gettingStarted",
        metaTitle: "Operational Roles & RBAC",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        tocItems: [
            { id: "roles-handoff", itemKey: "rolesHandoff", level: 2 },
            { id: "roles-matrix", itemKey: "rolesMatrix", level: 2 },
            { id: "roles-tiers", itemKey: "rolesTiers", level: 3 },
            { id: "roles-accounts", itemKey: "rolesAccounts", level: 2 },
        ],
        relatedRoutes: [
            { href: "/dashboard/settings", routeKey: "settings" },
            { href: "/dashboard/organizations", routeKey: "organizations" },
            { href: "/dashboard/developer", routeKey: "developer" },
        ],
    },
    organizations: {
        slug: "organizations",
        groupId: "infrastructure",
        metaTitle: "Organizations",
        roles: ["admin"],
        tocItems: [
            { id: "reg-organizations", itemKey: "regOrganizations", level: 2 },
            { id: "reg-organizations-steps", itemKey: "regOrganizationsSteps", level: 2 },
            { id: "reg-organizations-ref", itemKey: "regOrganizationsRef", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/organizations", routeKey: "organizations" }],
    },
    hubs: {
        slug: "hubs",
        groupId: "infrastructure",
        metaTitle: "Vertiport Hubs",
        roles: ["admin", "hub_operator"],
        tocItems: [
            { id: "reg-hubs", itemKey: "regHubs", level: 2 },
            { id: "reg-hubs-steps", itemKey: "regHubsSteps", level: 2 },
            { id: "reg-hubs-fields", itemKey: "regHubsFields", level: 2 },
            { id: "reg-hubs-statuses", itemKey: "regHubsStatuses", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/hubs", routeKey: "hubs" }],
    },
    drones: {
        slug: "drones",
        groupId: "infrastructure",
        metaTitle: "Drone Registry",
        roles: ["admin", "hub_operator", "pilot"],
        tocItems: [
            { id: "reg-drones", itemKey: "regDrones", level: 2 },
            { id: "reg-drones-steps", itemKey: "regDronesSteps", level: 2 },
            { id: "reg-drones-fields", itemKey: "regDronesFields", level: 2 },
            { id: "reg-drones-statuses", itemKey: "regDronesStatuses", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/drones", routeKey: "drones" }],
    },
    connectivity: {
        slug: "connectivity",
        groupId: "infrastructure",
        metaTitle: "Device Connectivity & PKI",
        roles: ["admin", "hub_operator", "pilot"],
        tocItems: [
            { id: "reg-connectivity", itemKey: "regConnectivity", level: 2 },
            { id: "reg-connectivity-steps", itemKey: "regConnectivitySteps", level: 2 },
            { id: "reg-connectivity-ref", itemKey: "regConnectivityRef", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/connectivity", routeKey: "connectivity" }],
    },
    "map-controls": {
        slug: "map-controls",
        groupId: "mapAirspace",
        metaTitle: "Cesium 3D/2D Map Controls",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        tocItems: [
            { id: "map-controls", itemKey: "mapControls", level: 2 },
            { id: "map-gestures", itemKey: "mapGestures", level: 2 },
            { id: "map-colors", itemKey: "mapColors", level: 2 },
        ],
        relatedRoutes: [
            { href: "/dashboard", routeKey: "dashboard" },
            { href: "/dashboard/control-center", routeKey: "controlCenter" },
        ],
    },
    airspace: {
        slug: "airspace",
        groupId: "mapAirspace",
        metaTitle: "Airspace & ED-269 Geofencing",
        roles: ["admin", "atc"],
        tocItems: [
            { id: "map-airspace", itemKey: "mapAirspace", level: 2 },
            { id: "map-airspace-steps", itemKey: "mapAirspaceSteps", level: 2 },
            { id: "map-airspace-datum", itemKey: "mapAirspaceDatum", level: 2 },
            { id: "map-airspace-statuses", itemKey: "mapAirspaceStatuses", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/airspace", routeKey: "airspace" }],
    },
    weather: {
        slug: "weather",
        groupId: "mapAirspace",
        metaTitle: "Weather & AIS Intelligence",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        tocItems: [
            { id: "map-weather", itemKey: "mapWeather", level: 2 },
            { id: "map-weather-steps", itemKey: "mapWeatherSteps", level: 2 },
            { id: "map-weather-ref", itemKey: "mapWeatherRef", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/weather", routeKey: "weather" }],
    },
    missions: {
        slug: "missions",
        groupId: "flightOps",
        metaTitle: "4D Mission Planning",
        roles: ["admin", "hub_operator", "pilot"],
        tocItems: [
            { id: "ops-missions", itemKey: "opsMissions", level: 2 },
            { id: "ops-missions-steps", itemKey: "opsMissionsSteps", level: 2 },
            { id: "ops-missions-fields", itemKey: "opsMissionsFields", level: 2 },
            { id: "ops-missions-statuses", itemKey: "opsMissionsStatuses", level: 2 },
        ],
        relatedRoutes: [
            { href: "/dashboard/missions", routeKey: "missions" },
            { href: "/dashboard/missions/new", routeKey: "newMission" },
        ],
    },
    flights: {
        slug: "flights",
        groupId: "flightOps",
        metaTitle: "Flight Plans & ATC Clearance",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        tocItems: [
            { id: "ops-flights", itemKey: "opsFlights", level: 2 },
            { id: "ops-flights-steps", itemKey: "opsFlightsSteps", level: 2 },
            { id: "ops-flights-fields", itemKey: "opsFlightsFields", level: 2 },
            { id: "ops-flights-statuses", itemKey: "opsFlightsStatuses", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/flights", routeKey: "flights" }],
    },
    fleet: {
        slug: "fleet",
        groupId: "flightOps",
        metaTitle: "Fleet Orchestration",
        roles: ["admin", "hub_operator"],
        tocItems: [
            { id: "ops-fleet", itemKey: "opsFleet", level: 2 },
            { id: "ops-fleet-steps", itemKey: "opsFleetSteps", level: 2 },
            { id: "ops-fleet-ref", itemKey: "opsFleetRef", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/fleet", routeKey: "fleet" }],
    },
    "control-center": {
        slug: "control-center",
        groupId: "safetySim",
        metaTitle: "Control Center, Cockpit & C2",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        tocItems: [
            { id: "safe-c2", itemKey: "safeC2", level: 2 },
            { id: "safe-c2-steps", itemKey: "safeC2Steps", level: 2 },
            { id: "safe-c2-conformance", itemKey: "safeC2Conformance", level: 2 },
            { id: "safe-c2-commands", itemKey: "safeC2Commands", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/control-center", routeKey: "controlCenter" }],
    },
    conflicts: {
        slug: "conflicts",
        groupId: "safetySim",
        metaTitle: "4D Foresight & Conflicts",
        roles: ["admin", "atc", "hub_operator"],
        tocItems: [
            { id: "safe-conflicts", itemKey: "safeConflicts", level: 2 },
            { id: "safe-conflicts-steps", itemKey: "safeConflictsSteps", level: 2 },
            { id: "safe-conflicts-statuses", itemKey: "safeConflictsStatuses", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/conflicts", routeKey: "conflicts" }],
    },
    emergency: {
        slug: "emergency",
        groupId: "safetySim",
        metaTitle: "Emergency & Blackbox Replay",
        roles: ["admin", "atc", "pilot"],
        tocItems: [
            { id: "safe-emergency", itemKey: "safeEmergency", level: 2 },
            { id: "safe-emergency-steps", itemKey: "safeEmergencySteps", level: 2 },
            { id: "safe-emergency-statuses", itemKey: "safeEmergencyStatuses", level: 2 },
        ],
        relatedRoutes: [{ href: "/dashboard/emergency", routeKey: "emergency" }],
    },
    simulation: {
        slug: "simulation",
        groupId: "safetySim",
        metaTitle: "Simulation, PX4 SITL & OEM",
        roles: ["admin", "hub_operator", "pilot"],
        tocItems: [
            { id: "safe-sim-oem", itemKey: "safeSimOem", level: 2 },
            { id: "safe-sim-steps", itemKey: "safeSimSteps", level: 2 },
            { id: "safe-px4-oem", itemKey: "safePx4Oem", level: 2 },
        ],
        relatedRoutes: [
            { href: "/dashboard/simulation", routeKey: "simulation" },
            { href: "/dashboard/connectivity", routeKey: "connectivity" },
            { href: "/dashboard/developer", routeKey: "developer" },
        ],
    },
};

const ANCHOR_TO_SLUG: ReadonlyMap<string, GuideTopicSlug> = (() => {
    const map = new Map<string, GuideTopicSlug>();
    for (const slug of GUIDE_TOPIC_SLUGS) {
        for (const item of GUIDE_TOPICS[slug].tocItems) {
            map.set(item.id, slug);
        }
    }
    map.set("qs-pipeline", "quickstart");
    return map;
})();

export const LEGACY_SECTION_TO_SLUG: Record<string, GuideTopicSlug> = {
    quickstart: "quickstart",
    roles: "roles",
    registryAssets: "organizations",
    tacticalMap: "map-controls",
    flightOperations: "missions",
    safetySimulation: "control-center",
};

export function isGuideTopicSlug(value: string | null | undefined): value is GuideTopicSlug {
    return Boolean(value && (GUIDE_TOPIC_SLUGS as readonly string[]).includes(value));
}

export function getGuideTopicHref(slug: GuideTopicSlug): string {
    return slug === "quickstart" ? "/guide" : `/guide/${slug}`;
}

export function getAdjacentGuideTopics(slug: GuideTopicSlug): {
    prev: GuideTopicSlug | null;
    next: GuideTopicSlug | null;
} {
    const index = GUIDE_TOPIC_SLUGS.indexOf(slug);
    return {
        prev: index > 0 ? GUIDE_TOPIC_SLUGS[index - 1] : null,
        next: index < GUIDE_TOPIC_SLUGS.length - 1 ? GUIDE_TOPIC_SLUGS[index + 1] : null,
    };
}

export function resolveLegacyGuideLocation(
    search: string,
    hash: string
): { slug: GuideTopicSlug; anchor: string | null } | null {
    const rawHash = hash.replace(/^#/, "").trim();
    const mappedAnchor = rawHash === "qs-pipeline" ? "qs-workflow" : rawHash;
    if (mappedAnchor) {
        const anchorSlug = ANCHOR_TO_SLUG.get(mappedAnchor);
        if (anchorSlug) {
            return { slug: anchorSlug, anchor: mappedAnchor };
        }
        const hashSectionSlug = LEGACY_SECTION_TO_SLUG[mappedAnchor];
        if (hashSectionSlug) {
            return { slug: hashSectionSlug, anchor: null };
        }
    }
    const sectionParam = new URLSearchParams(search).get("section")?.trim();
    if (sectionParam && LEGACY_SECTION_TO_SLUG[sectionParam]) {
        return {
            slug: LEGACY_SECTION_TO_SLUG[sectionParam],
            anchor: mappedAnchor || null,
        };
    }
    return null;
}
