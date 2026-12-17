import type { StandardRole } from "@/utils/auth/rbac";

export const GUIDE_SECTIONS = ["quickstart", "roles", "tacticalMap", "safetySimulation"] as const;

export type GuideSectionId = (typeof GUIDE_SECTIONS)[number];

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
    readonly guideSection: GuideSectionId;
    readonly roles: readonly StandardRole[];
    readonly hasMapShortcuts: boolean;
}

export const HELP_TOPICS: Record<HelpTopicId, HelpTopicSpec> = {
    dashboard: {
        id: "dashboard",
        guideSection: "quickstart",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    controlCenter: {
        id: "controlCenter",
        guideSection: "safetySimulation",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    connectivity: {
        id: "connectivity",
        guideSection: "safetySimulation",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    simulation: {
        id: "simulation",
        guideSection: "safetySimulation",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    missions: {
        id: "missions",
        guideSection: "tacticalMap",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    missionEditor: {
        id: "missionEditor",
        guideSection: "tacticalMap",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    flights: {
        id: "flights",
        guideSection: "quickstart",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    flightEditor: {
        id: "flightEditor",
        guideSection: "tacticalMap",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    flightDetail: {
        id: "flightDetail",
        guideSection: "quickstart",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    flightCockpit: {
        id: "flightCockpit",
        guideSection: "safetySimulation",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: true,
    },
    fleet: {
        id: "fleet",
        guideSection: "roles",
        roles: ["admin", "hub_operator"],
        hasMapShortcuts: false,
    },
    drones: {
        id: "drones",
        guideSection: "quickstart",
        roles: ["admin", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    hubs: {
        id: "hubs",
        guideSection: "quickstart",
        roles: ["admin", "hub_operator"],
        hasMapShortcuts: true,
    },
    organizations: {
        id: "organizations",
        guideSection: "roles",
        roles: ["admin"],
        hasMapShortcuts: false,
    },
    airspace: {
        id: "airspace",
        guideSection: "tacticalMap",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    airspaceEditor: {
        id: "airspaceEditor",
        guideSection: "tacticalMap",
        roles: ["admin", "atc"],
        hasMapShortcuts: true,
    },
    weather: {
        id: "weather",
        guideSection: "safetySimulation",
        roles: ["admin", "atc", "hub_operator", "pilot"],
        hasMapShortcuts: false,
    },
    conflicts: {
        id: "conflicts",
        guideSection: "safetySimulation",
        roles: ["admin", "atc", "hub_operator"],
        hasMapShortcuts: true,
    },
    emergency: {
        id: "emergency",
        guideSection: "safetySimulation",
        roles: ["admin", "atc", "pilot"],
        hasMapShortcuts: false,
    },
    developer: {
        id: "developer",
        guideSection: "safetySimulation",
        roles: ["admin"],
        hasMapShortcuts: false,
    },
    settings: {
        id: "settings",
        guideSection: "roles",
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

function isGuideSectionId(value: string | null | undefined): value is GuideSectionId {
    return Boolean(value && (GUIDE_SECTIONS as readonly string[]).includes(value));
}

export function parseGuideSectionFromLocation(hash: string, search: string): GuideSectionId | null {
    const normalizedHash = hash.replace(/^#/, "").trim();
    if (isGuideSectionId(normalizedHash)) {
        return normalizedHash;
    }
    const searchParam = new URLSearchParams(search).get("section")?.trim();
    if (isGuideSectionId(searchParam)) {
        return searchParam;
    }
    return null;
}
