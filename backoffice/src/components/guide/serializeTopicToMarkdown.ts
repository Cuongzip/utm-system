import { getMessages, translateRoleLabel, type AppLocale } from "@/i18n/locale";
import type { GuideTopicSlug } from "./guideCatalog";
import {
    CAPABILITY_MATRIX_ROWS,
    MAP_CONTROL_KEYS,
    QUICKSTART_STEPS,
    ROLE_PROFILES,
} from "./guideData";

interface StepLike {
    readonly title: string;
    readonly detail: string;
    readonly result: string;
}

interface FieldLike {
    readonly field: string;
    readonly rule: string;
    readonly purpose: string;
}

interface StatusLike {
    readonly status: string;
    readonly code: string;
    readonly meaning: string;
    readonly impact: string;
}

function escapeCell(value: string): string {
    return value.replace(/\|/g, "\\|").replace(/\r?\n/g, " ");
}

function pushSteps(
    lines: string[],
    heading: string,
    steps: readonly StepLike[],
    resultLabel: string
) {
    lines.push(`## ${heading}`, "");
    steps.forEach((step, idx) => {
        lines.push(`${idx + 1}. **${step.title}**: ${step.detail}`);
        lines.push(`   ${resultLabel} ${step.result}`);
    });
    lines.push("");
}

function pushFields(
    lines: string[],
    heading: string,
    fields: readonly FieldLike[],
    cols: { fieldCol: string; unitRuleCol: string; purposeCol: string }
) {
    lines.push(`## ${heading}`, "");
    lines.push(`| ${cols.fieldCol} | ${cols.unitRuleCol} | ${cols.purposeCol} |`);
    lines.push("| --- | --- | --- |");
    for (const row of fields) {
        lines.push(
            `| ${escapeCell(row.field)} | ${escapeCell(row.rule)} | ${escapeCell(row.purpose)} |`
        );
    }
    lines.push("");
}

function pushStatuses(
    lines: string[],
    heading: string,
    statuses: readonly StatusLike[],
    cols: { statusCol: string; meaningCol: string; impactCol: string }
) {
    lines.push(`## ${heading}`, "");
    lines.push(`| ${cols.statusCol} | ${cols.meaningCol} | ${cols.impactCol} |`);
    lines.push("| --- | --- | --- |");
    for (const row of statuses) {
        lines.push(
            `| ${escapeCell(row.code)} | ${escapeCell(row.meaning)} | ${escapeCell(row.impact)} |`
        );
    }
    lines.push("");
}

export async function copyTextToClipboard(text: string): Promise<boolean> {
    if (typeof navigator !== "undefined" && navigator.clipboard?.writeText) {
        try {
            await navigator.clipboard.writeText(text);
            return true;
        } catch {
            // Fall through to execCommand fallback on insecure HTTP origins
        }
    }
    if (typeof document === "undefined" || typeof document.execCommand !== "function") {
        return false;
    }
    const textarea = document.createElement("textarea");
    textarea.value = text;
    textarea.setAttribute("readonly", "");
    textarea.style.position = "fixed";
    textarea.style.opacity = "0";
    textarea.style.pointerEvents = "none";
    document.body.appendChild(textarea);
    textarea.select();
    try {
        return document.execCommand("copy");
    } catch {
        return false;
    } finally {
        document.body.removeChild(textarea);
    }
}

export function serializeGuideTopicMarkdown(slug: GuideTopicSlug, locale: AppLocale): string {
    const { guide } = getMessages(locale);
    const meta = guide.topics[slug];
    const cols = guide.commonTables;
    const lines: string[] = [`# ${meta.title}`, "", meta.summary, ""];

    if (slug === "quickstart") {
        const qs = guide.quickstart;
        lines.push(`## ${guide.actions.overviewHeading}`, "", ...qs.overviewBody, "");
        lines.push(`## ${qs.howToHeading}`, "", qs.howToIntro, "");
        for (const item of qs.howToItems) {
            lines.push(`- **${item.label}**: ${item.description}`);
        }
        lines.push("", `## ${qs.stepsHeading}`, "");
        QUICKSTART_STEPS.forEach((step) => {
            const entry = qs.steps[step.key];
            lines.push(`${step.number}. **${entry.title}**: ${entry.summary}`);
            lines.push(`   ${cols.stepResultLabel} ${entry.verification}`);
        });
        lines.push("");
        pushFields(lines, qs.checklistHeading, qs.checklistItems, cols);
        return lines.join("\n").trim();
    }

    if (slug === "roles") {
        const rs = guide.rolesSection;
        lines.push(`## ${rs.handoffHeading}`, "");
        for (const profile of ROLE_PROFILES) {
            const roleData = rs.profiles[profile.role];
            const roleName = translateRoleLabel(
                profile.role.replace(/_/g, " ").toUpperCase(),
                locale
            );
            lines.push(
                `${profile.handoffOrder}. **${roleName}** (\`${profile.role}\`): ${roleData.responsibility}`
            );
        }
        lines.push("", `## ${rs.capabilityHeading}`, "");
        const headerCols = ROLE_PROFILES.map((p) =>
            translateRoleLabel(p.role.replace(/_/g, " ").toUpperCase(), locale)
        );
        lines.push(`| ${rs.capabilityCol} | ${headerCols.join(" | ")} |`);
        lines.push(`| --- | ${headerCols.map(() => "---").join(" | ")} |`);
        for (const row of CAPABILITY_MATRIX_ROWS) {
            const cells = ROLE_PROFILES.map((p) => rs.accessLabels[row.accessByRole[p.role]]);
            lines.push(`| ${escapeCell(rs.capabilities[row.id])} | ${cells.join(" | ")} |`);
        }
        lines.push("");
        pushFields(lines, rs.tiersHeading, rs.accessTierExplain, cols);
        return lines.join("\n").trim();
    }

    if (slug === "map-controls") {
        const tm = guide.tacticalMapSection;
        lines.push(`## ${tm.gesturesSubheading}`, "");
        lines.push(`| ${tm.colAction} | ${tm.colMode2d} | ${tm.colMode3d} |`);
        lines.push("| --- | --- | --- |");
        for (const key of MAP_CONTROL_KEYS) {
            const row = tm.controls[key];
            lines.push(
                `| ${escapeCell(row.gesture)} | ${escapeCell(row.mode2d)} | ${escapeCell(row.mode3d)} |`
            );
        }
        lines.push("");
        pushFields(lines, tm.colorsSubheading, tm.colorLegend, cols);
        return lines.join("\n").trim();
    }

    if (slug === "airspace") {
        const tm = guide.tacticalMapSection;
        pushSteps(lines, tm.airspaceStepsHeading, tm.airspaceSteps, cols.stepResultLabel);
        lines.push(
            `## ${tm.airspaceDatumHeading}`,
            "",
            tm.airspaceSummary,
            "",
            `- ${tm.aglNote}`,
            `- ${tm.amslNote}`,
            ""
        );
        pushFields(lines, tm.airspaceDatumHeading, tm.airspaceFields, cols);
        pushStatuses(lines, tm.airspaceStatusesHeading, tm.airspaceStatuses, cols);
        return lines.join("\n").trim();
    }

    if (slug === "weather") {
        const tm = guide.tacticalMapSection;
        pushSteps(lines, tm.weatherStepsHeading, tm.weatherSteps, cols.stepResultLabel);
        pushFields(lines, tm.weatherRefHeading, tm.weatherFields, cols);
        pushStatuses(lines, tm.weatherRefHeading, tm.weatherStatuses, cols);
        return lines.join("\n").trim();
    }

    if (slug === "control-center") {
        const c2 = guide.safetySimulationSection.c2;
        pushSteps(lines, c2.stepsHeading, c2.steps, cols.stepResultLabel);
        pushFields(lines, c2.conformanceHeading, c2.conformanceFields, cols);
        pushStatuses(lines, c2.conformanceHeading, c2.conformanceStates, cols);
        pushFields(lines, c2.commandsHeading, c2.commandFields, cols);
        pushStatuses(lines, c2.commandsHeading, c2.commandStatuses, cols);
        return lines.join("\n").trim();
    }

    if (slug === "simulation") {
        const sim = guide.safetySimulationSection.simOem;
        pushSteps(lines, sim.stepsHeading, sim.steps, cols.stepResultLabel);
        pushFields(lines, sim.px4Heading, sim.sitlFields, cols);
        pushStatuses(lines, sim.px4Heading, sim.simStatuses, cols);
        return lines.join("\n").trim();
    }

    const moduleSections = {
        organizations: guide.registryAssetsSection.organizations,
        hubs: guide.registryAssetsSection.hubs,
        drones: guide.registryAssetsSection.drones,
        connectivity: guide.registryAssetsSection.connectivity,
        missions: guide.flightOperationsSection.missions,
        flights: guide.flightOperationsSection.flights,
        fleet: guide.flightOperationsSection.fleet,
        conflicts: guide.safetySimulationSection.conflicts,
        emergency: guide.safetySimulationSection.emergency,
    } as const;
    const mod = moduleSections[slug];
    pushSteps(lines, mod.stepsHeading, mod.steps, cols.stepResultLabel);
    if ("fields" in mod && "fieldsHeading" in mod) {
        pushFields(lines, mod.fieldsHeading, mod.fields, cols);
    }
    if ("statuses" in mod && "statusesHeading" in mod) {
        pushStatuses(lines, mod.statusesHeading, mod.statuses, cols);
    }
    return lines.join("\n").trim();
}
