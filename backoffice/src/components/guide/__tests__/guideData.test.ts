import { describe, expect, it } from "vitest";
import { enGuide } from "@/i18n/messages/en/guide";
import { viGuide } from "@/i18n/messages/vi/guide";
import { STANDARD_ROLES } from "@/utils/auth/rbac";
import { CAPABILITY_MATRIX_ROWS, ROLE_PROFILES } from "../guideData";
import { HELP_TOPICS, type HelpTopicId } from "../helpRouteResolver";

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

describe("guideData and bilingual messages", () => {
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

    it("contains zero literal em dashes or retired role identifiers in en and vi bundles", () => {
        const allText = [...collectAllStrings(enGuide), ...collectAllStrings(viGuide)];
        for (const text of allText) {
            expect(text.includes("\u2014")).toBe(false);
            expect(/\bflight_operator\b/i.test(text)).toBe(false);
            expect(/\bviewer\b/i.test(text)).toBe(false);
        }
    });

    it("provides non-empty purpose and 4 to 6 steps for every help topic in en and vi", () => {
        const topicIds = Object.keys(HELP_TOPICS) as HelpTopicId[];
        for (const id of topicIds) {
            const enTopic = enGuide.contextualHelp.topics[id];
            const viTopic = viGuide.contextualHelp.topics[id];

            expect(enTopic.title.trim().length).toBeGreaterThan(0);
            expect(viTopic.title.trim().length).toBeGreaterThan(0);
            expect(enTopic.purpose.trim().length).toBeGreaterThan(0);
            expect(viTopic.purpose.trim().length).toBeGreaterThan(0);

            expect(enTopic.steps.length).toBeGreaterThanOrEqual(4);
            expect(enTopic.steps.length).toBeLessThanOrEqual(6);
            expect(viTopic.steps.length).toBe(enTopic.steps.length);
            for (const step of [...enTopic.steps, ...viTopic.steps]) {
                expect(step.trim().length).toBeGreaterThan(0);
            }
        }
    });
});
