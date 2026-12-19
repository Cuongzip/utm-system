import type { StandardRole } from "@/utils/auth/rbac";
import type { GuideTopicSlug } from "./guideCatalog";

export type HelpTopicId =
    | "dashboard"
    | "controlCenter"
    | "connectivity"
    | "simulation"
    | "missions"
    | "missionEditor"
    | "flights"
    | "flightEditor"
    | "flightDetail"
    | "flightCockpit"
    | "fleet"
    | "drones"
    | "hubs"
    | "organizations"
    | "airspace"
    | "airspaceEditor"
    | "weather"
    | "conflicts"
    | "emergency"
    | "developer"
    | "settings";

export interface HelpTopicSpec {
    readonly id: HelpTopicId;
    readonly guideSlug: GuideTopicSlug;
    readonly guideAnchor: string;
    readonly roles: readonly StandardRole[];
    readonly hasMapShortcuts: boolean;
}

export const HELP_TOPICS: Record<HelpTopicId, HelpTopicSpec> = {
    dashboard: {
        id: "dashboard",
        guideSlug: "quickstart",
        guideAnchor: "qs-steps",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    controlCenter: {
        id: "controlCenter",
        guideSlug: "control-center",
        guideAnchor: "safe-c2",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    connectivity: {
        id: "connectivity",
        guideSlug: "connectivity",
        guideAnchor: "reg-connectivity",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    simulation: {
        id: "simulation",
        guideSlug: "simulation",
        guideAnchor: "safe-sim-oem",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    missions: {
        id: "missions",
        guideSlug: "missions",
        guideAnchor: "ops-missions",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    missionEditor: {
        id: "missionEditor",
        guideSlug: "missions",
        guideAnchor: "ops-missions-steps",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    flights: {
        id: "flights",
        guideSlug: "flights",
        guideAnchor: "ops-flights",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    flightEditor: {
        id: "flightEditor",
        guideSlug: "flights",
        guideAnchor: "ops-flights-steps",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    flightDetail: {
        id: "flightDetail",
        guideSlug: "flights",
        guideAnchor: "ops-flights-statuses",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    flightCockpit: {
        id: "flightCockpit",
        guideSlug: "control-center",
        guideAnchor: "safe-c2",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    fleet: {
        id: "fleet",
        guideSlug: "fleet",
        guideAnchor: "ops-fleet",
        roles: ["admin", "hub_operator"],
        hasMapShortcuts: false,
    },
    drones: {
        id: "drones",
        guideSlug: "drones",
        guideAnchor: "reg-drones",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    hubs: {
        id: "hubs",
        guideSlug: "hubs",
        guideAnchor: "reg-hubs",
        roles: ["admin", "hub_operator"],
        hasMapShortcuts: true,
    },
    organizations: {
        id: "organizations",
        guideSlug: "organizations",
        guideAnchor: "reg-organizations",
        roles: ["admin"],
        hasMapShortcuts: false,
    },
    airspace: {
        id: "airspace",
        guideSlug: "airspace",
        guideAnchor: "map-airspace",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    airspaceEditor: {
        id: "airspaceEditor",
        guideSlug: "airspace",
        guideAnchor: "map-airspace-steps",
        roles: ["admin", "atc"],
        hasMapShortcuts: true,
    },
    weather: {
        id: "weather",
        guideSlug: "weather",
        guideAnchor: "map-weather",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    conflicts: {
        id: "conflicts",
        guideSlug: "conflicts",
        guideAnchor: "safe-conflicts",
        roles: ["admin", "atc", "hub_operator"],
        hasMapShortcuts: true,
    },
    emergency: {
        id: "emergency",
        guideSlug: "emergency",
        guideAnchor: "safe-emergency",
        roles: ["admin", "atc", "pilot"],
        hasMapShortcuts: false,
    },
    developer: {
        id: "developer",
        guideSlug: "simulation",
        guideAnchor: "safe-px4-oem",
        roles: ["admin"],
        hasMapShortcuts: false,
    },
    settings: {
        id: "settings",
        guideSlug: "roles",
        guideAnchor: "roles-accounts",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
};

const ROUTE_MATCHERS: ReadonlyArray<{ pattern: RegExp; topicId: HelpTopicId }> = [
    { pattern: /^\/dashboard\/flights\/[^/]+\/cockpit$/, topicId: "flightCockpit" },
    { pattern: /^\/dashboard\/flights\/new$/, topicId: "flightEditor" },
    { pattern: /^\/dashboard\/flights\/[^/]+$/, topicId: "flightDetail" },
    { pattern: /^\/dashboard\/flights$/, topicId: "flights" },
    { pattern: /^\/dashboard\/missions\/new$/, topicId: "missionEditor" },
    { pattern: /^\/dashboard\/missions\/[^/]+$/, topicId: "missionEditor" },
    { pattern: /^\/dashboard\/missions$/, topicId: "missions" },
    { pattern: /^\/dashboard\/airspace\/new$/, topicId: "airspaceEditor" },
    { pattern: /^\/dashboard\/airspace\/[^/]+$/, topicId: "airspaceEditor" },
    { pattern: /^\/dashboard\/airspace$/, topicId: "airspace" },
    { pattern: /^\/dashboard\/control-center$/, topicId: "controlCenter" },
    { pattern: /^\/dashboard\/connectivity$/, topicId: "connectivity" },
    { pattern: /^\/dashboard\/simulation(?:\/[^/]+)?$/, topicId: "simulation" },
    { pattern: /^\/dashboard\/hubs$/, topicId: "hubs" },
    { pattern: /^\/dashboard\/drones$/, topicId: "drones" },
    { pattern: /^\/dashboard\/fleet$/, topicId: "fleet" },
    { pattern: /^\/dashboard\/organizations$/, topicId: "organizations" },
    { pattern: /^\/dashboard\/weather$/, topicId: "weather" },
    { pattern: /^\/dashboard\/conflicts$/, topicId: "conflicts" },
    { pattern: /^\/dashboard\/emergency(?:\/.*)?$/, topicId: "emergency" },
    { pattern: /^\/dashboard\/developer$/, topicId: "developer" },
    { pattern: /^\/dashboard\/settings$/, topicId: "settings" },
    { pattern: /^\/dashboard$/, topicId: "dashboard" },
];

function normalizePathname(pathname?: string | null): string {
    if (!pathname) return "/dashboard";
    const withoutQuery = pathname.split(/[?#]/, 1)[0] ?? "";
    const trimmed = withoutQuery.replace(/\/+$/, "");
    return trimmed || "/";
}

export function resolveHelpTopic(pathname?: string | null): HelpTopicSpec {
    const normalized = normalizePathname(pathname);
    for (const entry of ROUTE_MATCHERS) {
        if (entry.pattern.test(normalized)) {
            return HELP_TOPICS[entry.topicId];
        }
    }
    return HELP_TOPICS.dashboard;
}

export function buildGuideTopicHref(
    topic: Pick<HelpTopicSpec, "guideSlug" | "guideAnchor">
): string {
    return `/guide/${topic.guideSlug}#${topic.guideAnchor}`;
}
