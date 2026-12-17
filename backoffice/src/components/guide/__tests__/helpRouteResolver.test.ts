import { describe, expect, it } from "vitest";
import { STANDARD_ROLES } from "@/utils/auth/rbac";
import {
    GUIDE_SECTIONS,
    HELP_TOPICS,
    parseGuideSectionFromLocation,
    resolveHelpTopic,
    type HelpTopicId,
} from "../helpRouteResolver";

describe("helpRouteResolver", () => {
    it("resolves all 27 dashboard routes to their expected help topic", () => {
        const expectedRoutes: ReadonlyArray<[string, HelpTopicId]> = [
            ["/dashboard", "dashboard"],
            ["/dashboard/control-center", "controlCenter"],
            ["/dashboard/connectivity", "connectivity"],
            ["/dashboard/simulation", "simulation"],
            ["/dashboard/simulation/sim-42", "simulation"],
            ["/dashboard/missions", "missions"],
            ["/dashboard/missions/new", "missionEditor"],
            ["/dashboard/missions/m-123", "missionEditor"],
            ["/dashboard/flights", "flights"],
            ["/dashboard/flights/new", "flightEditor"],
            ["/dashboard/flights/f-123", "flightDetail"],
            ["/dashboard/flights/f-123/cockpit", "flightCockpit"],
            ["/dashboard/fleet", "fleet"],
            ["/dashboard/drones", "drones"],
            ["/dashboard/hubs", "hubs"],
            ["/dashboard/organizations", "organizations"],
            ["/dashboard/airspace", "airspace"],
            ["/dashboard/airspace/new", "airspaceEditor"],
            ["/dashboard/airspace/z-99", "airspaceEditor"],
            ["/dashboard/weather", "weather"],
            ["/dashboard/conflicts", "conflicts"],
            ["/dashboard/emergency", "emergency"],
            ["/dashboard/emergency/incidents", "emergency"],
            ["/dashboard/emergency/incidents/inc-77", "emergency"],
            ["/dashboard/emergency/trends", "emergency"],
            ["/dashboard/developer", "developer"],
            ["/dashboard/settings", "settings"],
        ];

        expect(expectedRoutes).toHaveLength(27);
        for (const [pathname, expectedTopic] of expectedRoutes) {
            expect(resolveHelpTopic(pathname).id).toBe(expectedTopic);
        }
    });

    it("normalizes trailing slashes, query parameters, and hash fragments", () => {
        expect(resolveHelpTopic("/dashboard/airspace/new/?tab=geometry#map").id).toBe(
            "airspaceEditor"
        );
        expect(resolveHelpTopic("/dashboard/flights/flt-1/cockpit/").id).toBe("flightCockpit");
        expect(resolveHelpTopic("/dashboard/").id).toBe("dashboard");
    });

    it("falls back safely to the dashboard topic for empty or unknown paths", () => {
        expect(resolveHelpTopic(undefined).id).toBe("dashboard");
        expect(resolveHelpTopic(null).id).toBe("dashboard");
        expect(resolveHelpTopic("").id).toBe("dashboard");
        expect(resolveHelpTopic("/dashboard/unknown-route").id).toBe("dashboard");
    });

    it("associates every help topic strictly with canonical RBAC roles and guide sections", () => {
        const validRoles = new Set<string>(STANDARD_ROLES);
        const validSections = new Set<string>(GUIDE_SECTIONS);

        for (const topic of Object.values(HELP_TOPICS)) {
            expect(validSections.has(topic.guideSection)).toBe(true);
            expect(topic.roles.length).toBeGreaterThan(0);
            for (const role of topic.roles) {
                expect(validRoles.has(role)).toBe(true);
            }
        }
    });

    it("parses guide sections from hash before query parameter", () => {
        expect(parseGuideSectionFromLocation("#tacticalMap", "")).toBe("tacticalMap");
        expect(parseGuideSectionFromLocation("", "?section=safetySimulation")).toBe(
            "safetySimulation"
        );
        expect(parseGuideSectionFromLocation("#roles", "?section=quickstart")).toBe("roles");
        expect(parseGuideSectionFromLocation("#unknown", "?section=invalid")).toBeNull();
    });
});
