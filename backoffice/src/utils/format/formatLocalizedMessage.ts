import { createTranslator } from "next-intl";
import {
    getCurrentLocale,
    isLocaleMessagesLoaded,
    MESSAGES,
    translateStatusLabel,
    type AppLocale,
} from "@/i18n/locale";
import { localizeServerText } from "./localizeServerText";
import { resolveEntityReferences, type EntityLookupSource } from "./resolveEntityReferences";

export interface LocalizedMessageLike {
    code?: string | null;
    params?: Record<string, unknown> | null;
    defaultMessage?: string | null;
}

export interface FormatLocalizedMessageOptions {
    entityMap?: EntityLookupSource;
    fallbackText?: string | null;
    separator?: string;
}

type ServerEventsMessages = {
    serverEvents: typeof MESSAGES.en.serverEvents;
};

type ServerEventKey = `serverEvents.${keyof ServerEventsMessages["serverEvents"]}`;

const enTranslator = createTranslator<ServerEventsMessages>({
    locale: "en",
    messages: { serverEvents: MESSAGES.en.serverEvents },
});
let viTranslator: ReturnType<typeof createTranslator<ServerEventsMessages>> | null = null;

function getTranslator(locale: AppLocale) {
    if (locale === "vi" && isLocaleMessagesLoaded("vi")) {
        if (!viTranslator) {
            viTranslator = createTranslator<ServerEventsMessages>({
                locale: "vi",
                messages: { serverEvents: MESSAGES.vi.serverEvents },
            });
        }
        return viTranslator;
    }
    return enTranslator;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === "object" && value !== null && !Array.isArray(value);
}

export function localizeWmoCode(
    weatherCode?: number | null,
    fallbackSummary?: string | null,
    locale: AppLocale = getCurrentLocale()
): string {
    const wmoCodes = MESSAGES[locale].weather.wmoCodes as Record<string, string>;
    if (weatherCode === undefined || weatherCode === null || Number.isNaN(weatherCode)) {
        return fallbackSummary?.trim()
            ? localizeServerText(fallbackSummary, locale)
            : wmoCodes.unknown;
    }
    const key = String(Math.trunc(weatherCode));
    return wmoCodes[key] ?? wmoCodes.generic.replace("{code}", key);
}

export function formatLocalizedMessage(
    msg?: LocalizedMessageLike | null,
    locale: AppLocale = getCurrentLocale(),
    options?: FormatLocalizedMessageOptions
): string {
    const fallback = msg?.defaultMessage ?? options?.fallbackText ?? "";
    const code = msg?.code?.trim();

    if (!code || !(code in MESSAGES.en.serverEvents)) {
        return fallback
            ? localizeServerText(fallback, locale, { entityMap: options?.entityMap })
            : "";
    }

    const rawParams = isRecord(msg?.params) ? msg.params : {};
    const params: Record<string, string | number> = {};
    const labels = MESSAGES[locale].domainLabels;

    for (const [k, val] of Object.entries(rawParams)) {
        if (val === undefined || val === null) continue;
        if (k === "detailCode" || k === "detailParams" || k === "items") continue;

        if (k === "direction") {
            const dirKey = String(val).trim().toLowerCase();
            params[k] = (labels.directions as Record<string, string>)[dirKey] ?? String(val);
        } else if (k === "status") {
            params[k] = translateStatusLabel(String(val), locale) ?? String(val);
        } else if (k === "action") {
            const upper = String(val).trim().toUpperCase();
            params[k] =
                (labels.responseActions as Record<string, string>)[upper] ??
                String(val).replace(/_/g, " ");
        } else if (typeof val === "number") {
            params[k] = val;
        } else if (typeof val === "string") {
            params[k] = options?.entityMap ? resolveEntityReferences(val, options.entityMap) : val;
        } else if (typeof val === "boolean") {
            params[k] = String(val);
        }
    }

    if (code === "WEATHER_CAUTION_PRECIPITATION" && rawParams.wmoCode !== undefined) {
        const wmo = Number(rawParams.wmoCode);
        if (!Number.isNaN(wmo)) {
            params.condition = localizeWmoCode(wmo, null, locale);
        }
    }

    if (typeof rawParams.detailCode === "string" && rawParams.detailCode.trim()) {
        params.detail = formatLocalizedMessage(
            {
                code: rawParams.detailCode,
                params: isRecord(rawParams.detailParams) ? rawParams.detailParams : undefined,
                defaultMessage: typeof rawParams.detail === "string" ? rawParams.detail : undefined,
            },
            locale,
            options
        );
    }

    if (Array.isArray(rawParams.items)) {
        const formattedItems = rawParams.items
            .map((entry) => {
                if (isRecord(entry) && typeof entry.code === "string") {
                    return formatLocalizedMessage(entry as LocalizedMessageLike, locale, options);
                }
                if (typeof entry === "string") {
                    return localizeServerText(entry, locale, { entityMap: options?.entityMap });
                }
                return "";
            })
            .filter(Boolean);
        params.details = formattedItems.join(" ");
    }

    const key =
        `serverEvents.${code as keyof ServerEventsMessages["serverEvents"]}` as ServerEventKey;
    try {
        const formatted = getTranslator(locale)(key, params);
        if (formatted) {
            return formatted;
        }
    } catch {
        // fall back to defaultMessage if template interpolation fails
    }

    return fallback ? localizeServerText(fallback, locale, { entityMap: options?.entityMap }) : "";
}

export function formatLocalizedMessages(
    msgs?: readonly (LocalizedMessageLike | null | undefined)[] | null,
    locale: AppLocale = getCurrentLocale(),
    options?: FormatLocalizedMessageOptions
): string {
    if (!msgs || msgs.length === 0) {
        return options?.fallbackText
            ? localizeServerText(options.fallbackText, locale, { entityMap: options?.entityMap })
            : "";
    }
    const parts = msgs
        .map((m) => (m ? formatLocalizedMessage(m, locale, options) : ""))
        .filter((s) => s.length > 0);
    if (parts.length > 0) {
        return parts.join(options?.separator ?? " ");
    }
    return options?.fallbackText
        ? localizeServerText(options.fallbackText, locale, { entityMap: options?.entityMap })
        : "";
}
