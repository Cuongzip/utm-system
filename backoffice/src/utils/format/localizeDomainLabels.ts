import { getCurrentLocale, MESSAGES, type AppLocale } from "@/i18n";
import { localizeServerText } from "./localizeServerText";

export function localizeResponseAction(
    action?: string | null,
    locale: AppLocale = getCurrentLocale(),
    uppercase = false
): string {
    if (!action) return "";
    const key = action.trim().toUpperCase();
    const mapped =
        (MESSAGES[locale].domainLabels.responseActions as Record<string, string>)[key] ??
        action.replace(/_/g, " ");
    return uppercase ? mapped.toUpperCase() : mapped;
}

export function localizeAlertTypeTitle(
    rawType?: string | null,
    locale: AppLocale = getCurrentLocale()
): string {
    if (!rawType) return "";
    const upper = rawType.trim().toUpperCase();
    const mapped = (MESSAGES[locale].domainLabels.alertTypeTitles as Record<string, string>)[upper];
    if (mapped) {
        return mapped;
    }
    return localizeServerText(rawType, locale).replace(/_/g, " ").toUpperCase();
}

export function localizeSimEventType(
    rawType?: string | null,
    locale: AppLocale = getCurrentLocale()
): string {
    if (!rawType) return "";
    const upper = rawType.trim().toUpperCase();
    return (
        (MESSAGES[locale].domainLabels.simEventTypes as Record<string, string>)[upper] ??
        upper.replace(/_/g, " ")
    );
}

export function localizeSimScenario(
    rawScenario?: string | null,
    locale: AppLocale = getCurrentLocale()
): string {
    if (!rawScenario) return "";
    const trimmed = rawScenario.trim();
    const labels = MESSAGES[locale].domainLabels;
    const byScenario = (labels.simScenarios as Record<string, string>)[trimmed.toLowerCase()];
    if (byScenario) return byScenario;
    const byAction = (labels.responseActions as Record<string, string>)[trimmed.toUpperCase()];
    if (byAction) return byAction.toUpperCase();
    return trimmed.replace(/_/g, " ").toUpperCase();
}
