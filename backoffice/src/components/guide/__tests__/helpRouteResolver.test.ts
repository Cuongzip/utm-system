import { describe, expect, it } from "vitest";
import { STANDARD_ROLES } from "@/utils/auth/rbac";
import { GUIDE_TOPICS, GUIDE_TOPIC_SLUGS, resolveLegacyGuideLocation } from "../guideCatalog";
import {
    HELP_TOPICS,
    buildGuideTopicHref,
    resolveHelpTopic,
    type HelpTopicId,
} from "../helpRouteResolver";

describe("helpRouteResolver & guideCatalog legacy resolver", () => {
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

    it("associates every help topic strictly with canonical RBAC roles, valid slugs, and valid TOC anchors", () => {
        const validRoles = new Set<string>(STANDARD_ROLES);
        const validSlugs = new Set<string>(GUIDE_TOPIC_SLUGS);

        for (const topic of Object.values(HELP_TOPICS)) {
            expect(validSlugs.has(topic.guideSlug)).toBe(true);
            const topicAnchors = new Set(
                GUIDE_TOPICS[topic.guideSlug].tocItems.map((item) => item.id)
            );
            expect(topicAnchors.has(topic.guideAnchor)).toBe(true);
            expect(buildGuideTopicHref(topic)).toBe(
                `/guide/${topic.guideSlug}#${topic.guideAnchor}`
            );
            expect(topic.roles.length).toBeGreaterThan(0);
            for (const role of topic.roles) {
                expect(validRoles.has(role)).toBe(true);
            }
        }
    });

    it("resolves legacy ?section= and #anchor URLs cleanly to new /guide/[slug]#anchor targets", () => {
        expect(resolveLegacyGuideLocation("?section=tacticalMap", "#map-airspace-steps")).toEqual({
            slug: "airspace",
            anchor: "map-airspace-steps",
        });
        expect(resolveLegacyGuideLocation("", "#reg-drones-statuses")).toEqual({
            slug: "drones",
            anchor: "reg-drones-statuses",
        });
        expect(resolveLegacyGuideLocation("", "#ops-flights-fields")).toEqual({
            slug: "flights",
            anchor: "ops-flights-fields",
        });
        expect(resolveLegacyGuideLocation("?section=safetySimulation", "")).toEqual({
            slug: "control-center",
            anchor: null,
        });
        expect(resolveLegacyGuideLocation("", "#roles")).toEqual({
            slug: "roles",
            anchor: null,
        });
        expect(resolveLegacyGuideLocation("", "#qs-pipeline")).toEqual({
            slug: "quickstart",
            anchor: "qs-workflow",
        });
        expect(resolveLegacyGuideLocation("?section=invalid", "#unknown")).toBeNull();
    });
});
