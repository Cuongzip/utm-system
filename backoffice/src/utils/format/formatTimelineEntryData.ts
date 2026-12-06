import { getCurrentLocale, MESSAGES, type AppLocale } from "@/i18n";
import { localizeResponseAction } from "./localizeDomainLabels";
import { localizeServerText, type LocalizeServerTextOptions } from "./localizeServerText";
import { resolveEntityReferences } from "./resolveEntityReferences";

export function formatTimelineEntryData(
    data?: Record<string, unknown> | null,
    locale: AppLocale = getCurrentLocale(),
    options?: LocalizeServerTextOptions
): string {
    if (!data) return "";
    const parts: string[] = [];
    const labels = MESSAGES[locale].domainLabels;

    for (const [rawKey, rawVal] of Object.entries(data)) {
        if (rawVal == null || rawVal === "") continue;
        const strVal = String(rawVal).trim();
        if (!strVal) continue;

        const keyLabel = (labels.timelineDataKeys as Record<string, string>)[rawKey] ?? rawKey;
        let displayVal: string;

        if (rawKey === "action" || rawKey === "commandType") {
            displayVal = localizeResponseAction(strVal, locale);
        } else if (rawKey === "flightEvent") {
            displayVal =
                (labels.flightLifecycleEvents as Record<string, string>)[strVal.toUpperCase()] ??
                strVal.replace(/_/g, " ");
        } else if (rawKey === "timeoutSeconds") {
            displayVal = `${strVal}s`;
        } else if (rawKey === "touchdownAlt") {
            displayVal = `${strVal}m`;
        } else if (rawKey === "autoExecuted") {
            const isTrue = rawVal === true || strVal.toLowerCase() === "true";
            displayVal = isTrue ? labels.timelineValues.yes : labels.timelineValues.no;
        } else if (
            rawKey === "resolvedBy" ||
            rawKey === "confirmedBy" ||
            rawKey === "rejectedBy" ||
            rawKey === "operator"
        ) {
            if (strVal.toLowerCase() === "system") {
                displayVal = labels.timelineValues.system;
            } else if (strVal.toLowerCase() === "operator") {
                displayVal = labels.timelineValues.operator;
            } else {
                displayVal = resolveEntityReferences(strVal, options?.entityMap);
            }
        } else if (rawKey === "notes") {
            displayVal = localizeServerText(strVal, locale, options);
        } else {
            displayVal = resolveEntityReferences(strVal, options?.entityMap);
        }

        parts.push(`${keyLabel}: ${displayVal}`);
    }

    return parts.join(" · ");
}
