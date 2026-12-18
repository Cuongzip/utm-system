import { useEffect, useState } from "react";
import type { KcContext } from "../KcContext";
import type { I18n } from "../i18n";

export type AuthLocale = "en" | "vi";

const LOCALE_STORAGE_KEY = "utm_locale";
const LOCALE_COOKIE_NAME = "NEXT_LOCALE";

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

  return readCookieLocale() ?? "en";
}

function persistLocalePreference(next: AuthLocale): void {
  if (typeof window !== "undefined") {
    try {
      window.localStorage.setItem(LOCALE_STORAGE_KEY, next);
    } catch {
      // ignore storage errors
    }
  }

  if (typeof document !== "undefined") {
    try {
      document.cookie = `${LOCALE_COOKIE_NAME}=${next}; path=/; max-age=31536000; SameSite=Lax`;
      document.documentElement.lang = next;
    } catch {
      // ignore DOM write errors
    }
  }
}

export function useAuthLocale(kcContext: KcContext, i18n: I18n) {
  const [locale, setLocaleState] = useState<AuthLocale>(() =>
    resolveInitialLocale(kcContext, i18n)
  );

  useEffect(() => {
    document.documentElement.lang = locale;
  }, [locale]);

  function setLocale(next: AuthLocale) {
    persistLocalePreference(next);
    setLocaleState(next);

    if (kcContext.realm.internationalizationEnabled) {
      const targetLang = i18n.enabledLanguages.find(
        (entry) => parseAuthLocale(entry.languageTag) === next
      );
      if (
        targetLang?.href &&
        targetLang.href !== "#" &&
        !targetLang.href.startsWith("https://gist.github.com/")
      ) {
        window.location.href = targetLang.href;
      }
    }
  }

  return { locale, setLocale };
}
