"use client";

import { useSyncExternalStore } from "react";
import {
    DEFAULT_LOCALE,
    getCurrentLocale,
    getStoredLocale,
    isLocaleMessagesLoaded,
    loadLocaleMessages,
    LOCALE_CHANGE_EVENT,
    type AppLocale,
} from "./locale";

function subscribeLocale(callback: () => void): () => void {
    if (typeof window === "undefined") return () => {};
    const handleStorage = () => {
        const stored = getStoredLocale();
        if (stored === "vi" && !isLocaleMessagesLoaded("vi")) {
            void loadLocaleMessages("vi");
            return;
        }
        callback();
    };
    window.addEventListener("storage", handleStorage);
    window.addEventListener(LOCALE_CHANGE_EVENT, callback);
    return () => {
        window.removeEventListener("storage", handleStorage);
        window.removeEventListener(LOCALE_CHANGE_EVENT, callback);
    };
}

function getServerLocaleSnapshot(): AppLocale {
    return DEFAULT_LOCALE;
}

export function useAppLocale(): AppLocale {
    return useSyncExternalStore(subscribeLocale, getCurrentLocale, getServerLocaleSnapshot);
}
