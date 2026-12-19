import { describe, expect, it } from "vitest";
import { enGuide } from "@/i18n/messages/en/guide";
import { viGuide } from "@/i18n/messages/vi/guide";
import { STANDARD_ROLES } from "@/utils/auth/rbac";
import { GUIDE_GROUPS, GUIDE_GROUP_IDS, GUIDE_TOPICS, GUIDE_TOPIC_SLUGS } from "../guideCatalog";
import { CAPABILITY_MATRIX_ROWS, COMPACT_MAP_CONTROL_KEYS, ROLE_PROFILES } from "../guideData";
import { HELP_TOPICS, type HelpTopicId } from "../helpRouteResolver";
import { serializeGuideTopicMarkdown } from "../serializeTopicToMarkdown";

function collectAllStrings(value: unknown): string[] {
    if (typeof value === "string") {
        return [value];
    }
    if (Array.isArray(value)) {
        return value.flatMap(collectAllStrings);
    }
    if (value && typeof value === "object") {
        return Object.values(value).flatMap(collectAllStrings);
    }
    return [];
}

describe("guideData, 5-group / 16-slug catalog, and bilingual messages", () => {
    it("aligns role profiles strictly with the 4 canonical RBAC roles", () => {
        const profileRoles = ROLE_PROFILES.map((p) => p.role).sort();
        const canonicalRoles = [...STANDARD_ROLES].sort();
        expect(profileRoles).toEqual(canonicalRoles);

        const orders = ROLE_PROFILES.map((p) => p.handoffOrder);
        expect(orders).toEqual([1, 2, 3, 4]);
    });

    it("derives all 12 capability rows with valid access levels for every role", () => {
        expect(CAPABILITY_MATRIX_ROWS).toHaveLength(12);
        const validLevels = new Set(["full", "scoped", "read", "none"]);
        for (const row of CAPABILITY_MATRIX_ROWS) {
            for (const role of STANDARD_ROLES) {
                expect(validLevels.has(row.accessByRole[role])).toBe(true);
            }
        }
    });

    it("organizes all 16 topic slugs into 5 collapsible groups with unique TOC anchors and bilingual copy", () => {
        expect(GUIDE_GROUPS).toHaveLength(5);
        expect(GUIDE_GROUP_IDS).toHaveLength(5);
        expect(GUIDE_TOPIC_SLUGS).toHaveLength(16);

        const groupedSlugs = GUIDE_GROUPS.flatMap((group) => group.topics);
        expect(groupedSlugs).toEqual([...GUIDE_TOPIC_SLUGS]);

        const seenIds = new Set<string>();
        for (const slug of GUIDE_TOPIC_SLUGS) {
            const topic = GUIDE_TOPICS[slug];
            expect(topic.tocItems.length).toBeGreaterThanOrEqual(3);
            expect(enGuide.guide.topics[slug].title.trim().length).toBeGreaterThan(0);
            expect(viGuide.guide.topics[slug].title.trim().length).toBeGreaterThan(0);
            expect(enGuide.guide.topics[slug].summary.trim().length).toBeGreaterThan(0);
            expect(viGuide.guide.topics[slug].summary.trim().length).toBeGreaterThan(0);

            for (const entry of topic.tocItems) {
                expect(seenIds.has(entry.id)).toBe(false);
                seenIds.add(entry.id);
            }

            const md = serializeGuideTopicMarkdown(slug, "en");
            expect(md).toContain(`# ${enGuide.guide.topics[slug].title}`);
            expect(md.includes("\u2014")).toBe(false);
        }
    });

    it("documents Drone steps, field purposes, and all 6 operational statuses in en and vi", () => {
        const enDrone = enGuide.guide.registryAssetsSection.drones;
        const viDrone = viGuide.guide.registryAssetsSection.drones;

        expect(enDrone.steps.length).toBeGreaterThanOrEqual(5);
        expect(viDrone.steps.length).toBe(enDrone.steps.length);
        expect(enDrone.fields.length).toBeGreaterThanOrEqual(12);
        expect(viDrone.fields.length).toBe(enDrone.fields.length);

        const droneStatuses = enDrone.statuses.map((s) => s.status);
        for (const expected of [
            "available",
            "in_flight",
            "charging",
            "maintenance",
            "offline",
            "retired",
        ]) {
            expect(droneStatuses).toContain(expected);
        }
    });

    it("contains zero literal em dashes or retired role identifiers in en and vi bundles", () => {
        const allText = [...collectAllStrings(enGuide), ...collectAllStrings(viGuide)];
        for (const text of allText) {
            expect(text.includes("\u2014")).toBe(false);
            expect(/\bflight_operator\b/i.test(text)).toBe(false);
            expect(/\bviewer\b/i.test(text)).toBe(false);
        }
    });

    it("provides non-empty purpose, compact map shortcuts, and 3 to 5 steps for every help topic in en and vi", () => {
        for (const controlKey of COMPACT_MAP_CONTROL_KEYS) {
            const enShortcut = enGuide.contextualHelp.mapShortcuts[controlKey];
            const viShortcut = viGuide.contextualHelp.mapShortcuts[controlKey];
            expect(enShortcut.gesture.trim().length).toBeGreaterThan(0);
            expect(enShortcut.action.trim().length).toBeGreaterThan(0);
            expect(viShortcut.gesture.trim().length).toBeGreaterThan(0);
            expect(viShortcut.action.trim().length).toBeGreaterThan(0);
        }

        const topicIds = Object.keys(HELP_TOPICS) as HelpTopicId[];
        for (const id of topicIds) {
            const enTopic = enGuide.contextualHelp.topics[id];
            const viTopic = viGuide.contextualHelp.topics[id];

            expect(enTopic.title.trim().length).toBeGreaterThan(0);
            expect(viTopic.title.trim().length).toBeGreaterThan(0);
            expect(enTopic.purpose.trim().length).toBeGreaterThan(0);
            expect(viTopic.purpose.trim().length).toBeGreaterThan(0);

            expect(enTopic.steps.length).toBeGreaterThanOrEqual(3);
            expect(enTopic.steps.length).toBeLessThanOrEqual(5);
            expect(viTopic.steps.length).toBe(enTopic.steps.length);
            for (const step of [...enTopic.steps, ...viTopic.steps]) {
                expect(step.trim().length).toBeGreaterThan(0);
            }
        }
    });
});
