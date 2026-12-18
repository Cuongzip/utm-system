import { useEffect, useMemo } from "react";
import type { KcContext } from "../KcContext";
import type { I18n } from "../i18n";

export type AuthLocale = "en" | "vi";

const LOCALE_STORAGE_KEY = "utm_locale";

function parseAuthLocale(raw?: string | null): AuthLocale | null {
  if (!raw) return null;
  const normalized = raw.trim().toLowerCase();
  if (normalized === "vi" || normalized.startsWith("vi-")) return "vi";
  if (normalized === "en" || normalized.startsWith("en-")) return "en";
  return null;
}

function readCookieLocale(): AuthLocale | null {
  if (typeof document === "undefined") return null;
  const match = document.cookie.match(/(?:^|;\s*)NEXT_LOCALE=([^;]+)/);
  return parseAuthLocale(match?.[1]);
}

function resolveInitialLocale(kcContext: KcContext, i18n: I18n): AuthLocale {
  if (typeof window !== "undefined") {
    const params = new URLSearchParams(window.location.search);
    const fromQuery = parseAuthLocale(params.get("kc_locale") ?? params.get("lang"));
    if (fromQuery) return fromQuery;
  }

  if (kcContext.realm.internationalizationEnabled) {
    const fromServer = parseAuthLocale(
      kcContext.locale?.currentLanguageTag ?? i18n.currentLanguage.languageTag
    );
    if (fromServer) return fromServer;
  }

  if (typeof window !== "undefined") {
    try {
      const fromStorage = parseAuthLocale(window.localStorage.getItem(LOCALE_STORAGE_KEY));
      if (fromStorage) return fromStorage;
    } catch {
      // ignore storage errors
    }
  }

  return (
    readCookieLocale() ??
    (typeof navigator !== "undefined" ? parseAuthLocale(navigator.language) : null) ??
    "en"
  );
}

export function useAuthLocale(kcContext: KcContext, i18n: I18n): AuthLocale {
  const locale = useMemo(
    () => resolveInitialLocale(kcContext, i18n),
    [kcContext, i18n]
  );

  useEffect(() => {
    document.documentElement.lang = locale;
  }, [locale]);

  return locale;
}
