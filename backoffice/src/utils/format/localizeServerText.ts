import { createTranslator } from "next-intl";
import { getCurrentLocale, isLocaleMessagesLoaded, MESSAGES, type AppLocale } from "@/i18n/locale";
import { resolveEntityReferences, type EntityLookupSource } from "./resolveEntityReferences";
import { getViServerTextRules } from "./serverText";

type ServerEventsMessages = {
    serverEvents: (typeof MESSAGES)["en"]["serverEvents"];
};

type ServerEventKey = `serverEvents.${keyof ServerEventsMessages["serverEvents"]}`;

const enServerEventTranslator = createTranslator<ServerEventsMessages>({
    locale: "en",
    messages: { serverEvents: MESSAGES.en.serverEvents },
});
let viServerEventTranslator: ReturnType<typeof createTranslator<ServerEventsMessages>> | null =
    null;

function getServerEventTranslator(locale: AppLocale) {
    if (locale === "vi" && isLocaleMessagesLoaded("vi")) {
        if (!viServerEventTranslator) {
            viServerEventTranslator = createTranslator<ServerEventsMessages>({
                locale: "vi",
                messages: { serverEvents: MESSAGES.vi.serverEvents },
            });
        }
        return viServerEventTranslator;
    }
    return enServerEventTranslator;
}

export interface LocalizeServerTextOptions {
    entityMap?: EntityLookupSource;
    data?: Record<string, unknown> | null;
}

function tryFormatStructuredServerEvent(
    data: Record<string, unknown> | null | undefined,
    locale: AppLocale,
    entityMap?: EntityLookupSource
): string | undefined {
    if (!data || typeof data.messageKey !== "string") {
        return undefined;
    }
    const messageKey = data.messageKey;
    if (!(messageKey in MESSAGES[locale].serverEvents)) {
        return undefined;
    }

    const rawParams =
        data.messageParams &&
        typeof data.messageParams === "object" &&
        !Array.isArray(data.messageParams)
            ? (data.messageParams as Record<string, unknown>)
            : {};

    const params: Record<string, string | number> = {};
    const actionLabels = MESSAGES[locale].domainLabels.responseActions as Record<string, string>;

    for (const [k, val] of Object.entries(rawParams)) {
        if (val === undefined || val === null) continue;
        if (k === "incidentMessageKey" || k === "incidentMessageParams") continue;

        if (k === "action") {
            const upper = String(val).trim().toUpperCase();
            params[k] = actionLabels[upper] ?? upper.replace(/_/g, " ");
        } else if (k === "reason") {
            params[k] = localizeServerText(String(val), locale, { entityMap });
        } else if (typeof val === "number") {
            params[k] = val;
        } else if (typeof val === "string") {
            params[k] = resolveEntityReferences(val, entityMap);
        } else if (typeof val === "boolean") {
            params[k] = String(val);
        }
    }

    if (messageKey === "ALERT_AUTO_FAILSAFE") {
        const nestedKey =
            typeof rawParams.incidentMessageKey === "string"
                ? rawParams.incidentMessageKey
                : undefined;
        const nestedParams =
            rawParams.incidentMessageParams &&
            typeof rawParams.incidentMessageParams === "object" &&
            !Array.isArray(rawParams.incidentMessageParams)
                ? (rawParams.incidentMessageParams as Record<string, unknown>)
                : undefined;
        const rawIncidentMsg =
            typeof rawParams.incidentMessage === "string" ? rawParams.incidentMessage : "";
        const nestedData =
            nestedKey && nestedKey !== "ALERT_AUTO_FAILSAFE"
                ? { messageKey: nestedKey, messageParams: nestedParams ?? {} }
                : undefined;
        params.incidentText = localizeServerText(rawIncidentMsg, locale, {
            entityMap,
            data: nestedData,
        });
    }

    const key =
        `serverEvents.${messageKey as keyof ServerEventsMessages["serverEvents"]}` as ServerEventKey;
    try {
        const formatted = getServerEventTranslator(locale)(key, params);
        return formatted || undefined;
    } catch {
        return undefined;
    }
}

export function localizeServerText(
    raw?: string | null,
    locale: AppLocale = getCurrentLocale(),
    options?: LocalizeServerTextOptions
): string {
    const structured = tryFormatStructuredServerEvent(options?.data, locale, options?.entityMap);
    if (structured) {
        return structured;
    }

    if (!raw) return "";

    const trimmed = raw.trim();
    if (!trimmed) return "";

    const labels = MESSAGES[locale].domainLabels;

    const timelineMatch = (labels.timelineEvents as Record<string, string>)[trimmed.toLowerCase()];
    if (timelineMatch) {
        return timelineMatch;
    }

    const diagMatch = (labels.onboardDiagnostics as Record<string, string>)[trimmed.toUpperCase()];
    if (diagMatch) {
        return diagMatch;
    }

    let result = resolveEntityReferences(trimmed, options?.entityMap);

    if (locale !== "vi") {
        const enLifecycle = MESSAGES.en.domainLabels.flightLifecycleEvents as Record<
            string,
            string
        >;
        return result
            .replace(
                /^AUTO FAILSAFE:\s*([A-Z0-9_-]+)\s+executing for\s+[a-z0-9_]+\.\s*/i,
                "Auto failsafe ($1) · "
            )
            .replace(
                /\b(FLIGHT_[A-Z0-9_]+)\b/g,
                (token) => enLifecycle[token] ?? token.replace(/_/g, " ")
            )
            .replace(/\b([a-z]+)_([a-z0-9_]+)\b/g, (match) => match.replace(/_/g, " "));
    }

    for (const [pattern, replacement] of getViServerTextRules()) {
        if (typeof replacement === "string") {
            result = result.replace(pattern, replacement);
        } else {
            result = result.replace(pattern, replacement);
        }
    }

    return result;
}
