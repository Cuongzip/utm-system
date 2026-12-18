import type { Locale as DateFnsLocale } from "date-fns";
import { enUS } from "date-fns/locale/en-US";
import { enMessages } from "./messages/en";

export type AppLocale = "en" | "vi";

export const DEFAULT_LOCALE: AppLocale = "en";
const LOCALE_STORAGE_KEY = "utm_locale";
const LOCALE_COOKIE_NAME = "NEXT_LOCALE";
export const LOCALE_CHANGE_EVENT = "utm:locale-change";
let isLocaleHydrated = false;

export type AppMessages = typeof enMessages;

let viMessagesCache: AppMessages | null = null;
let viMessagesPromise: Promise<AppMessages> | null = null;
let viDateFnsLocaleCache: DateFnsLocale | null = null;

export function isLocaleMessagesLoaded(locale: AppLocale): boolean {
    return locale === "en" || viMessagesCache !== null;
}

export function getMessages(locale: AppLocale): AppMessages {
    return locale === "vi" ? (viMessagesCache ?? enMessages) : enMessages;
}

export function loadLocaleMessages(locale: AppLocale): Promise<AppMessages> {
    if (locale === "en") return Promise.resolve(enMessages);
    if (viMessagesCache) return Promise.resolve(viMessagesCache);
    if (!viMessagesPromise) {
        viMessagesPromise = Promise.all([import("./messages/vi"), import("date-fns/locale/vi")])
            .then(([mod, dateFnsMod]) => {
                viMessagesCache = mod.viMessages;
                viDateFnsLocaleCache = dateFnsMod.vi;
                if (typeof window !== "undefined") {
                    window.dispatchEvent(new Event(LOCALE_CHANGE_EVENT));
                }
                return mod.viMessages;
            })
            .catch((err) => {
                viMessagesPromise = null;
                throw err;
            });
    }
    return viMessagesPromise;
}

export const MESSAGES: Record<AppLocale, AppMessages> = {
    en: enMessages,
    get vi(): AppMessages {
        return viMessagesCache ?? enMessages;
    },
};

function isValidLocale(val: unknown): val is AppLocale {
    return val === "en" || val === "vi";
}

function readCookieLocale(): AppLocale | null {
    if (typeof document === "undefined") return null;
    const match = document.cookie.match(/(?:^|;\s*)NEXT_LOCALE=([^;]+)/);
    const val = match?.[1]?.trim();
    return isValidLocale(val) ? val : null;
}

export function getStoredLocale(): AppLocale {
    if (typeof window === "undefined") return DEFAULT_LOCALE;
    try {
        const stored = window.localStorage.getItem(LOCALE_STORAGE_KEY);
        if (isValidLocale(stored)) return stored;
    } catch {
        // ignore storage access issues
    }
    return readCookieLocale() ?? DEFAULT_LOCALE;
}

export function getCurrentLocale(): AppLocale {
    if (typeof window === "undefined" || !isLocaleHydrated) return DEFAULT_LOCALE;
    const stored = getStoredLocale();
    if (stored === "vi" && !viMessagesCache) return DEFAULT_LOCALE;
    return stored;
}

export function markLocaleHydrated(): AppLocale {
    if (typeof window === "undefined") return DEFAULT_LOCALE;
    const wasHydrated = isLocaleHydrated;
    isLocaleHydrated = true;
    const stored = getStoredLocale();
    if (!wasHydrated) {
        try {
            document.documentElement.lang = stored;
        } catch {
            // ignore DOM write issues
        }
        if (stored === "vi" && !viMessagesCache) {
            void loadLocaleMessages("vi");
        } else {
            window.dispatchEvent(new Event(LOCALE_CHANGE_EVENT));
        }
    }
    return stored === "vi" && !viMessagesCache ? DEFAULT_LOCALE : stored;
}

export function setCurrentLocale(next: AppLocale): void {
    if (!isValidLocale(next) || typeof window === "undefined") return;
    isLocaleHydrated = true;
    try {
        window.localStorage.setItem(LOCALE_STORAGE_KEY, next);
    } catch {
        // ignore storage quota errors
    }
    try {
        document.cookie = `${LOCALE_COOKIE_NAME}=${next}; path=/; max-age=31536000; SameSite=Lax`;
        document.documentElement.lang = next;
    } catch {
        // ignore cookie write issues
    }
    if (next === "vi" && !viMessagesCache) {
        void loadLocaleMessages("vi");
        return;
    }
    window.dispatchEvent(new Event(LOCALE_CHANGE_EVENT));
}

export function getDateFnsLocale(locale: AppLocale = getCurrentLocale()): DateFnsLocale {
    return locale === "vi" ? (viDateFnsLocaleCache ?? enUS) : enUS;
}

export function translateStatusLabel(
    rawStatus?: string | null,
    locale: AppLocale = getCurrentLocale()
): string | undefined {
    if (!rawStatus) return undefined;
    const normalized = rawStatus
        .trim()
        .toLowerCase()
        .replace(/[-\s]+/g, "_");
    const map = MESSAGES[locale].enums.statusLabels as Record<string, string>;
    return map[normalized];
}

export function formatStatusFallback(rawStatus?: string | null): string {
    if (!rawStatus) return "";
    const normalized = rawStatus.trim().replace(/[_-]+/g, " ").toLowerCase();
    return normalized ? normalized.charAt(0).toUpperCase() + normalized.slice(1) : "";
}

export function translateRoleLabel(
    rawRole?: string | null,
    locale: AppLocale = getCurrentLocale()
): string {
    const map = MESSAGES[locale].enums.roles as Record<string, string>;
    if (!rawRole) return MESSAGES[locale].enums.statusLabels.unknown;
    const key = rawRole.trim().toUpperCase();
    return map[key] ?? rawRole;
}
